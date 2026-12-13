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

data class SourceVideoMeta(
    val uri: Uri,
    val displayName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int
)

data class RenderPatternOutput(
    val pattern: CidPattern,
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

    suspend fun renderPattern(
        context: Context,
        meta: SourceVideoMeta,
        pattern: CidPattern,
        maxSourceWindowMs: Long,
        onStatus: (String, Int) -> Unit
    ): RenderPatternOutput {
        val startWallMs = System.currentTimeMillis()
        val plan = PatternTimelinePlanner.buildPlan(
            sourceDurationMs = meta.durationMs,
            pattern = pattern,
            maxSourceWindowMs = maxSourceWindowMs
        )
        require(plan.slices.isNotEmpty()) { "Video is too short for pattern ${pattern.code}" }

        val workDir = File(context.cacheDir, "cidlab_${pattern.code}_${System.currentTimeMillis()}").apply { mkdirs() }
        val freezeDir = File(workDir, "freeze").apply { mkdirs() }
        val tempMp4 = File(workDir, "${pattern.fileTag()}.mp4")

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

            val baseSpatialEffects = buildSpatialEffects(pattern, meta)
            val editedItems = plan.slices.map { slice ->
                val freezeJpg = if (slice.kind == SliceKind.FREEZE_ZOOM) freezeFiles[slice.srcStartMs] else null
                if (slice.kind == SliceKind.FREEZE_ZOOM && freezeJpg != null && freezeJpg.exists()) {
                    val effects = buildList<Effect> {
                        addAll(baseSpatialEffects)
                        add(
                            SmoothZoomGlEffect(
                                zoomStart = slice.zoomStart,
                                zoomEnd = slice.zoomEnd,
                                durationUs = slice.outDurationMs * 1_000L,
                                anchorX = slice.anchorX,
                                anchorY = slice.anchorY,
                                tiltDeg = slice.tiltDeg,
                                panDriftX = 0f
                            )
                        )
                    }
                    val imgMedia = MediaItem.Builder()
                        .setUri(Uri.fromFile(freezeJpg))
                        .setMimeType(MimeTypes.IMAGE_JPEG)
                        .setImageDurationMs(slice.outDurationMs)
                        .build()
                    EditedMediaItem.Builder(imgMedia)
                        .setDurationUs(slice.outDurationMs * 1_000L)
                        .setFrameRate(30)
                        .setRemoveAudio(true)
                        .setEffects(Effects(emptyList(), effects))
                        .build()
                } else {
                    val safeStart = slice.srcStartMs.coerceIn(0L, (meta.durationMs - 100L).coerceAtLeast(0L))
                    val safeEnd = if (slice.kind == SliceKind.FREEZE_ZOOM) {
                        (safeStart + 160L).coerceAtMost(meta.durationMs)
                    } else {
                        slice.srcEndMs.coerceIn(safeStart + 100L, meta.durationMs)
                    }
                    val clipSpeed = if (slice.kind == SliceKind.FREEZE_ZOOM) {
                        ((safeEnd - safeStart).coerceAtLeast(80L).toFloat() / slice.outDurationMs.toFloat())
                            .coerceIn(0.25f, 1.5f)
                    } else {
                        slice.speed
                    }
                    val effects = buildList<Effect> {
                        if (kotlin.math.abs(clipSpeed - 1.0f) > 0.005f) {
                            add(SpeedChangeEffect(clipSpeed))
                        }
                        addAll(baseSpatialEffects)
                        val needsCam = slice.zoomStart > 1.005f ||
                            kotlin.math.abs(slice.zoomEnd - slice.zoomStart) > 0.005f ||
                            kotlin.math.abs(slice.tiltDeg) > 0.05f ||
                            kotlin.math.abs(slice.panDriftX) > 0.001f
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
                        .setEffects(Effects(emptyList(), effects))
                        .build()
                }
            }

            val sequence = EditedMediaItemSequence.Builder(editedItems).build()
            val composition = Composition.Builder(listOf(sequence)).build()

            onStatus("${pattern.code} Render လုပ်နေသည်...", 20)
            runTransformer(context, composition, tempMp4) { pct ->
                val scaled = 20 + (pct * 0.75f).toInt()
                onStatus("${pattern.code} Render ($pct%)...", scaled.coerceIn(20, 95))
            }

            onStatus("Gallery (Movies/CIDLab) သို့ သိမ်းနေသည်...", 97)
            val baseName = meta.displayName.substringBeforeLast('.').take(24)
            val exportTitle = "${pattern.fileTag()}_${baseName}.mp4"
            val (galleryUri, relPath) = GalleryExportHelper.saveVideoToGallery(context, tempMp4, exportTitle)

            val elapsed = (System.currentTimeMillis() - startWallMs) / 1000.0
            onStatus("ပြီးပါပြီ (${"%.1f".format(elapsed)}s)", 100)

            return RenderPatternOutput(
                pattern = pattern,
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

    private fun buildSpatialEffects(pattern: CidPattern, meta: SourceVideoMeta): List<Effect> {
        val list = mutableListOf<Effect>()
        if (pattern.colorAndCrop) {
            list.add(Crop(-0.94f, 0.94f, -0.94f, 0.94f))
            list.add(Contrast(0.10f))
            list.add(
                HslAdjustment.Builder()
                    .adjustSaturation(10f)
                    .adjustHue(4f)
                    .adjustLightness(2f)
                    .build()
            )
        }
        if (pattern.mirrorHorizontal) {
            list.add(
                ScaleAndRotateTransformation.Builder()
                    .setScale(-1f, 1f)
                    .build()
            )
        }
        // Normalize output resolution to max 720p for fast phone testing
        val targetHeight = minOf(meta.height.coerceAtLeast(360), 720)
        list.add(Presentation.createForHeight(targetHeight))
        return list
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
