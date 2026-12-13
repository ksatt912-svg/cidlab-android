package com.cidlab.app.engine

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

object Mp4LosslessMerger {

    suspend fun mergeMp4Files(
        partFiles: List<File>,
        outputFile: File,
        onProgress: ((mergedParts: Int, totalParts: Int) -> Unit)? = null
    ): File = withContext(Dispatchers.IO) {
        val validParts = partFiles.filter { it.exists() && it.length() > 1024L }
        require(validParts.isNotEmpty()) { "No valid rendered part MP4 files to merge" }

        outputFile.parentFile?.mkdirs()
        if (validParts.size == 1) {
            validParts.first().copyTo(outputFile, overwrite = true)
            onProgress?.invoke(1, 1)
            return@withContext outputFile
        }

        val tmpOut = File(outputFile.parentFile, "${outputFile.name}.tmp")
        tmpOut.delete()

        var muxer: MediaMuxer? = null
        try {
            val firstEx = MediaExtractor()
            var hasVideo = false
            var hasAudio = false
            var outVideoTrack = -1
            var outAudioTrack = -1
            var defaultVideoFrameUs = 33_333L
            var defaultAudioFrameUs = 23_220L

            try {
                firstEx.setDataSource(validParts.first().absolutePath)
                muxer = MediaMuxer(tmpOut.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                var videoRotation = 0
                for (i in 0 until firstEx.trackCount) {
                    val fmt = firstEx.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("video/") && !hasVideo) {
                        outVideoTrack = muxer.addTrack(fmt)
                        hasVideo = true
                        if (fmt.containsKey(MediaFormat.KEY_ROTATION)) {
                            videoRotation = runCatching { fmt.getInteger(MediaFormat.KEY_ROTATION) }.getOrDefault(0)
                        }
                        val fps = runCatching { fmt.getInteger(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(30)
                        if (fps in 15..120) defaultVideoFrameUs = 1_000_000L / fps.toLong()
                    } else if (mime.startsWith("audio/") && !hasAudio) {
                        outAudioTrack = muxer.addTrack(fmt)
                        hasAudio = true
                        val sr = runCatching { fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(44100)
                        if (sr >= 8000) defaultAudioFrameUs = (1024L * 1_000_000L) / sr.toLong()
                    }
                }
                if (!hasVideo) error("First part MP4 has no video track")
                if (videoRotation == 0) {
                    val mmr = MediaMetadataRetriever()
                    try {
                        mmr.setDataSource(validParts.first().absolutePath)
                        videoRotation = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                    } catch (_: Throwable) {
                    } finally {
                        runCatching { mmr.release() }
                    }
                }
                if (videoRotation == 90 || videoRotation == 180 || videoRotation == 270) {
                    muxer.setOrientationHint(videoRotation)
                }
                muxer.start()
            } finally {
                runCatching { firstEx.release() }
            }

            val buffer = ByteBuffer.allocate(2 * 1024 * 1024)
            val info = MediaCodec.BufferInfo()
            var baseOffsetUs = 0L
            var lastWrittenVideoPtsUs = -1L
            var lastWrittenAudioPtsUs = -1L

            validParts.forEachIndexed { partIdx, partFile ->
                val ex = MediaExtractor()
                var partMaxVideoRelUs = 0L
                var partMaxAudioRelUs = 0L
                try {
                    ex.setDataSource(partFile.absolutePath)
                    var inVideoTrack = -1
                    var inAudioTrack = -1
                    for (i in 0 until ex.trackCount) {
                        val mime = ex.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                        if (mime.startsWith("video/") && inVideoTrack < 0 && hasVideo) {
                            inVideoTrack = i
                            ex.selectTrack(i)
                        } else if (mime.startsWith("audio/") && inAudioTrack < 0 && hasAudio) {
                            inAudioTrack = i
                            ex.selectTrack(i)
                        }
                    }

                    var firstVideoPtsUs = -1L
                    var firstAudioPtsUs = -1L
                    while (true) {
                        val tr = ex.sampleTrackIndex
                        if (tr < 0) break
                        buffer.clear()
                        val sz = ex.readSampleData(buffer, 0)
                        if (sz < 0) break
                        val samplePtsUs = ex.sampleTime.coerceAtLeast(0L)
                        val sampleFlags = ex.sampleFlags

                        when (tr) {
                            inVideoTrack -> {
                                if (firstVideoPtsUs < 0L) firstVideoPtsUs = samplePtsUs
                                val relUs = (samplePtsUs - firstVideoPtsUs).coerceAtLeast(0L)
                                var outPts = baseOffsetUs + relUs
                                if (lastWrittenVideoPtsUs >= 0L && outPts <= lastWrittenVideoPtsUs) {
                                    outPts = lastWrittenVideoPtsUs + 1_000L
                                }
                                info.offset = 0
                                info.size = sz
                                info.presentationTimeUs = outPts
                                info.flags = sampleFlags
                                muxer!!.writeSampleData(outVideoTrack, buffer, info)
                                lastWrittenVideoPtsUs = outPts
                                if (relUs > partMaxVideoRelUs) partMaxVideoRelUs = relUs
                            }
                            inAudioTrack -> {
                                if (firstAudioPtsUs < 0L) firstAudioPtsUs = samplePtsUs
                                val relUs = (samplePtsUs - firstAudioPtsUs).coerceAtLeast(0L)
                                var outPts = baseOffsetUs + relUs
                                if (lastWrittenAudioPtsUs >= 0L && outPts <= lastWrittenAudioPtsUs) {
                                    outPts = lastWrittenAudioPtsUs + 1_000L
                                }
                                info.offset = 0
                                info.size = sz
                                info.presentationTimeUs = outPts
                                info.flags = sampleFlags
                                muxer!!.writeSampleData(outAudioTrack, buffer, info)
                                lastWrittenAudioPtsUs = outPts
                                if (relUs > partMaxAudioRelUs) partMaxAudioRelUs = relUs
                            }
                        }
                        ex.advance()
                    }
                } finally {
                    runCatching { ex.release() }
                }

                val partAdvanceUs = maxOf(
                    partMaxVideoRelUs + defaultVideoFrameUs,
                    if (hasAudio) partMaxAudioRelUs + defaultAudioFrameUs else 0L
                )
                baseOffsetUs += partAdvanceUs
                onProgress?.invoke(partIdx + 1, validParts.size)
            }

            muxer!!.stop()
            muxer.release()
            muxer = null

            if (outputFile.exists()) outputFile.delete()
            if (!tmpOut.renameTo(outputFile)) {
                tmpOut.copyTo(outputFile, overwrite = true)
                tmpOut.delete()
            }
            outputFile
        } catch (ce: CancellationException) {
            tmpOut.delete()
            throw ce
        } catch (err: Throwable) {
            tmpOut.delete()
            throw err
        } finally {
            runCatching { muxer?.release() }
        }
    }
}
