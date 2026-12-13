package com.cidlab.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Contrast
import androidx.media3.effect.Crop
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt

data class SourceVideoMeta(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int
)

data class RenderPatternOutput(
    val label: String,
    val galleryUri: Uri,
    val savedRelativePath: String,
    val outputDurationMs: Long,
    val elapsedSec: Double,
    val playClips: Int,
    val freezeClips: Int
)

@OptIn(UnstableApi::class)
object PatternVideoRenderer {

    suspend fun probeVideo(context: Context, uri: Uri, fallbackName: String): SourceVideoMeta =
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
                val rawW = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 1280
                val rawH = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 720
                val rot = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                val (w, h) = if (rot == 90 || rot == 270) rawH to rawW else rawW to rawH
                SourceVideoMeta(uri = uri, displayName = fallbackName, durationMs = dur, width = w, height = h)
            } finally {
                runCatching { retriever.release() }
            }
        }

    suspend fun extractPreviewFrame(context: Context, uri: Uri, timeMs: Long): Bitmap? =
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val us = timeMs.coerceAtLeast(0L) * 1_000L
                val raw = retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)
                    ?: retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?: return@withContext null
                // Downscale preview bitmap gently if 4K so UI stays crisp and fast
                val maxSide = 960
                val longSide = maxOf(raw.width, raw.height)
                if (longSide > maxSide) {
                    val scale = maxSide.toFloat() / longSide.toFloat()
                    val scaled = Bitmap.createScaledBitmap(
                        raw,
                        (raw.width * scale).roundToInt().coerceAtLeast(1),
                        (raw.height * scale).roundToInt().coerceAtLeast(1),
                        true
                    )
                    if (scaled !== raw) raw.recycle()
                    scaled
                } else {
                    raw
                }
            } catch (_: Throwable) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

    fun computeTargetDimensions(meta: SourceVideoMeta, config: LabConfig): Pair<Int, Int> {
        val crop = config.cropMargins.clamped()
        val croppedW = (meta.width * (1f - crop.left - crop.right)).roundToInt().coerceAtLeast(120)
        val croppedH = (meta.height * (1f - crop.top - crop.bottom)).roundToInt().coerceAtLeast(120)

        return when (config.aspectRatio) {
            AspectRatioOption.ORIGINAL -> {
                val shortSide = minOf(croppedW, croppedH)
                val longSide = maxOf(croppedW, croppedH)
                if (shortSide > 720 || longSide > 1280) {
                    val s = minOf(720f / shortSide, 1280f / longSide)
                    evenDim((croppedW * s).roundToInt()) to evenDim((croppedH * s).roundToInt())
                } else {
                    evenDim(croppedW) to evenDim(croppedH)
                }
            }
            AspectRatioOption.RATIO_16_9 -> 1280 to 720
            AspectRatioOption.RATIO_9_16 -> 720 to 1280
            AspectRatioOption.RATIO_1_1 -> 720 to 720
            AspectRatioOption.RATIO_4_5 -> 720 to 900
            AspectRatioOption.RATIO_4_3 -> 960 to 720
            AspectRatioOption.CUSTOM -> {
                val rw = config.customRatioW.coerceIn(1f, 32f)
                val rh = config.customRatioH.coerceIn(1f, 32f)
                if (rw >= rh) {
                    val h = 720f
                    val w = (h * (rw / rh)).coerceAtMost(1280f)
                    evenDim(w.roundToInt()) to evenDim((w * (rh / rw)).roundToInt())
                } else {
                    val w = 720f
                    val h = (w * (rh / rw)).coerceAtMost(1280f)
                    evenDim((h * (rw / rh)).roundToInt()) to evenDim(h.roundToInt())
                }
            }
        }
    }

    private fun evenDim(v: Int): Int = ((v.coerceAtLeast(240)) / 2) * 2

    suspend fun renderConfig(
        context: Context,
        meta: SourceVideoMeta,
        config: LabConfig,
        label: String,
        maxSourceWindowMs: Long,
        onStatus: (String, Int) -> Unit
    ): RenderPatternOutput {
        val startWallMs = System.currentTimeMillis()
        val plan = PatternTimelinePlanner.buildPlan(
            sourceDurationMs = meta.durationMs,
            config = config,
            maxSourceWindowMs = maxSourceWindowMs
        )
        require(plan.slices.isNotEmpty()) { "Video is too short for this timeline setup" }

        val workDir = File(context.cacheDir, "cidlab_${System.currentTimeMillis()}").apply { mkdirs() }
        val freezeDir = File(workDir, "freeze").apply { mkdirs() }
        val fileTag = config.fileTag(label)
        val tempMp4 = File(workDir, "$fileTag.mp4")

        try {
            val freezeSlices = plan.slices.filter { it.kind == SliceKind.FREEZE_ZOOM }
            val freezeFiles = if (freezeSlices.isNotEmpty()) {
                onStatus("Freeze frame ထုတ်နေသည် (${freezeSlices.size} ပုံ)...", 10)
                extractFreezeFrameJpegs(
                    context = context,
                    sourceUri = meta.uri,
                    timestampsMs = freezeSlices.map { it.srcStartMs }.distinct(),
                    outDir = freezeDir
                )
            } else {
                emptyMap()
            }

            val (targetW, targetH) = computeTargetDimensions(meta, config)
            val crop = config.cropMargins.clamped()
            val delogoEffect = if (config.delogoBoxes.isNotEmpty()) DelogoBlurGlEffect(config.delogoBoxes) else null
            val postVisualEffect = VisualPostGlEffect(
                brightness = config.brightness,
                microGrain = config.microGrain,
                vignette = config.vignette,
                borderInsetPct = config.borderInsetPct
            )
            val hasPostVisual = !postVisualEffect.isNoOp(targetW, targetH)

            val compositionPostEffects = buildList<Effect> {
                if (abs(config.contrast) > 0.005f) {
                    add(Contrast(config.contrast.coerceIn(-0.4f, 0.4f)))
                }
                if (abs(config.hueDeg) > 0.2f || abs(config.saturation) > 0.2f) {
                    add(
                        HslAdjustment.Builder()
                            .adjustHue(config.hueDeg.coerceIn(-45f, 45f))
                            .adjustSaturation(config.saturation.coerceIn(-50f, 50f))
                            .build()
                    )
                }
                if (hasPostVisual) {
                    add(postVisualEffect)
                }
            }

            val editedItems = plan.slices.map { slice ->
                val freezeJpg = if (slice.kind == SliceKind.FREEZE_ZOOM) freezeFiles[slice.srcStartMs] else null
                val sliceEffects = buildList<Effect> {
                    if (slice.kind == SliceKind.PLAY && abs(slice.speed - 1.0f) > 0.005f) {
                        add(SpeedChangeEffect(slice.speed))
                    }
                    // 1. Delogo blur in original source coordinates BEFORE crop/mirror/zoom
                    if (delogoEffect != null) {
                        add(delogoEffect)
                    }
                    // 2. Manual Crop Margins (NDC: y=+1 top, y=-1 bottom)
                    if (!crop.isZero) {
                        add(
                            Crop(
                                (-1f + 2f * crop.left).coerceIn(-1f, 0.7f),
                                (1f - 2f * crop.right).coerceIn(-0.7f, 1f),
                                (-1f + 2f * crop.bottom).coerceIn(-1f, 0.7f),
                                (1f - 2f * crop.top).coerceIn(-0.7f, 1f)
                            )
                        )
                    }
                    // 3. Mirror Horizontal
                    if (config.mirrorHorizontal) {
                        add(
                            ScaleAndRotateTransformation.Builder()
                                .setScale(-1f, 1f)
                                .build()
                        )
                    }
                    // 4. Freeze-Zoom / Dynamic Camera / Rotation
                    val needsCam = slice.zoomStart > 1.005f ||
                        slice.zoomEnd > 1.005f ||
                        abs(slice.zoomEnd - slice.zoomStart) > 0.005f ||
                        abs(slice.tiltDeg) > 0.05f ||
                        abs(slice.panDriftX) > 0.001f
                    if (needsCam) {
                        add(
                            SmoothZoomGlEffect(
                                zoomStart = slice.zoomStart,
                                zoomEnd = slice.zoomEnd,
                                durationUs = slice.outDurationMs * 1_000L,
                                anchorX = slice.anchorX,
                                anchorY = slice.anchorY,
                                tiltDeg = slice.tiltDeg,
                                panDriftX = slice.panDriftX
                            )
                        )
                    }
                    // 5. Aspect Ratio & Fit Mode
                    if (config.aspectRatio != AspectRatioOption.ORIGINAL && config.fitMode == RatioFitMode.BLUR_BG) {
                        add(AspectBlurBackdropGlEffect(targetW, targetH))
                    } else {
                        val layout = if (config.aspectRatio != AspectRatioOption.ORIGINAL && config.fitMode == RatioFitMode.FILL_CROP) {
                            Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
                        } else {
                            Presentation.LAYOUT_SCALE_TO_FIT
                        }
                        add(Presentation.createForWidthAndHeight(targetW, targetH, layout))
                    }
                }

                if (slice.kind == SliceKind.FREEZE_ZOOM && freezeJpg != null && freezeJpg.exists()) {
                    val imgMedia = MediaItem.Builder()
                        .setUri(Uri.fromFile(freezeJpg))
                        .setMimeType(MimeTypes.IMAGE_JPEG)
                        .setImageDurationMs(slice.outDurationMs)
                        .build()
                    EditedMediaItem.Builder(imgMedia)
                        .setDurationUs(slice.outDurationMs * 1_000L)
                        .setFrameRate(30)
                        .setRemoveAudio(true)
                        .setEffects(Effects(emptyList(), sliceEffects))
                        .build()
                } else {
                    val safeStart = slice.srcStartMs.coerceIn(0L, (meta.durationMs - 100L).coerceAtLeast(0L))
                    val safeEnd = if (slice.kind == SliceKind.FREEZE_ZOOM) {
                        (safeStart + 160L).coerceAtMost(meta.durationMs)
                    } else {
                        slice.srcEndMs.coerceIn(safeStart + 100L, meta.durationMs)
                    }
                    val effectiveEffects = if (slice.kind == SliceKind.FREEZE_ZOOM) {
                        val fallbackSpeed = ((safeEnd - safeStart).coerceAtLeast(80L).toFloat() / slice.outDurationMs.toFloat())
                            .coerceIn(0.25f, 1.5f)
                        listOf(SpeedChangeEffect(fallbackSpeed)) + sliceEffects
                    } else {
                        sliceEffects
                    }
                    val media = MediaItem.Builder()
                        .setUri(meta.uri)
                        .setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionMs(safeStart)
                                .setEndPositionMs(safeEnd)
                                .build()
                        )
                        .build()
                    EditedMediaItem.Builder(media)
                        .setRemoveAudio(true)
                        .setEffects(Effects(emptyList(), effectiveEffects))
                        .build()
                }
            }

            val sequence = EditedMediaItemSequence.Builder(editedItems).build()
            val compBuilder = Composition.Builder(listOf(sequence))
            if (compositionPostEffects.isNotEmpty()) {
                compBuilder.setEffects(Effects(emptyList(), compositionPostEffects))
            }
            val composition = compBuilder.build()

            onStatus("$label Render လုပ်နေသည်...", 20)
            runTransformer(context, composition, tempMp4) { pct ->
                val scaled = 20 + (pct * 0.75f).toInt()
                onStatus("$label Render ($pct%)...", scaled.coerceIn(20, 95))
            }

            onStatus("Gallery (Movies/CIDLab) သို့ သိမ်းနေသည်...", 97)
            val baseName = meta.displayName.substringBeforeLast('.').take(20)
            val exportTitle = "${fileTag}_${baseName}.mp4"
            val (galleryUri, relPath) = GalleryExportHelper.saveVideoToGallery(context, tempMp4, exportTitle)

            val elapsed = (System.currentTimeMillis() - startWallMs) / 1000.0
            onStatus("ပြီးပါပြီ (${"%.1f".format(elapsed)}s)", 100)

            return RenderPatternOutput(
                label = label,
                galleryUri = galleryUri,
                savedRelativePath = relPath,
                outputDurationMs = plan.totalOutputMs,
                elapsedSec = elapsed,
                playClips = plan.playCount,
                freezeClips = plan.freezeCount
            )
        } finally {
            runCatching { workDir.deleteRecursively() }
        }
    }

    private suspend fun runTransformer(
        context: Context,
        composition: Composition,
        outFile: File,
        onPercent: (Int) -> Unit
    ) {
        val deferred = CompletableDeferred<ExportResult>()
        withContext(Dispatchers.Main) {
            val encoderFactory = DefaultEncoderFactory.Builder(context.applicationContext)
                .setEnableFallback(true)
                .build()
            val transformer = Transformer.Builder(context.applicationContext)
                .setEncoderFactory(encoderFactory)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setMaxDelayBetweenMuxerSamplesMs(C.TIME_UNSET)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        if (!deferred.isCompleted) deferred.complete(exportResult)
                    }

                    override fun onError(
                        composition: Composition,
                        exportResult: ExportResult,
                        exportException: ExportException
                    ) {
                        if (!deferred.isCompleted) deferred.completeExceptionally(exportException)
                    }
                })
                .build()

            transformer.start(composition, outFile.absolutePath)

            val holder = ProgressHolder()
            val pollJob = launch {
                while (isActive && !deferred.isCompleted) {
                    val state = transformer.getProgress(holder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onPercent(holder.progress.coerceIn(0, 100))
                    }
                    delay(200L)
                }
            }

            try {
                deferred.await()
            } catch (ce: CancellationException) {
                runCatching { transformer.cancel() }
                throw ce
            } finally {
                pollJob.cancel()
            }
        }
    }

    private suspend fun extractFreezeFrameJpegs(
        context: Context,
        sourceUri: Uri,
        timestampsMs: List<Long>,
        outDir: File
    ): Map<Long, File> = withContext(Dispatchers.IO) {
        val result = mutableMapOf<Long, File>()
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, sourceUri)
            timestampsMs.forEachIndexed { idx, tsMs ->
                val atUs = tsMs.coerceAtLeast(0L) * 1_000L
                val bmp = runCatching {
                    retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }.getOrNull() ?: return@forEachIndexed
                val outFile = File(outDir, "frz_${idx}_${tsMs}.jpg")
                try {
                    FileOutputStream(outFile).use { fos ->
                        bmp.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                    }
                    if (outFile.exists() && outFile.length() > 256L) {
                        result[tsMs] = outFile
                    }
                } finally {
                    runCatching { bmp.recycle() }
                }
            }
        } finally {
            runCatching { retriever.release() }
        }
        result
    }
}
