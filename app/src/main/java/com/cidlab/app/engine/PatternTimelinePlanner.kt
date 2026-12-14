package com.cidlab.app.engine

import kotlin.math.roundToLong

enum class SliceKind {
    PLAY,
    FREEZE_ZOOM
}

data class PlannedSlice(
    val index: Int,
    val kind: SliceKind,
    val srcStartMs: Long,
    val srcEndMs: Long,
    val outDurationMs: Long,
    val speed: Float,
    val zoomStart: Float,
    val zoomEnd: Float,
    val anchorX: Float,
    val anchorY: Float,
    val tiltDeg: Float,
    val panDriftX: Float
)

data class PatternPlan(
    val slices: List<PlannedSlice>,
    val playCount: Int,
    val freezeCount: Int,
    val totalOutputMs: Long,
    val sourceCoveredMs: Long
)

object PatternTimelinePlanner {
    private val jitterSteps = floatArrayOf(-0.6f, 0.8f, -0.9f, 0.5f, -0.4f, 1.0f, -0.7f, 0.4f)
    private val camZooms = floatArrayOf(1.04f, 1.11f, 1.06f, 1.14f, 1.05f, 1.10f)
    private val camAnchorsX = floatArrayOf(0.45f, 0.55f, 0.47f, 0.53f, 0.44f, 0.56f)
    private val camAnchorsY = floatArrayOf(0.47f, 0.53f, 0.50f, 0.46f, 0.54f, 0.50f)
    private val camDrifts = floatArrayOf(0.018f, -0.018f, 0.014f, -0.016f, 0.016f, -0.014f)

    fun buildPlan(
        sourceDurationMs: Long,
        config: LabConfig,
        maxSourceWindowMs: Long = Long.MAX_VALUE,
        startOffsetMs: Long = 0L
    ): PatternPlan {
        val safeStartMs = startOffsetMs.coerceIn(0L, (sourceDurationMs - 300L).coerceAtLeast(0L))
        val windowEndMs = if (maxSourceWindowMs == Long.MAX_VALUE) {
            sourceDurationMs
        } else {
            (safeStartMs + maxSourceWindowMs).coerceAtMost(sourceDurationMs)
        }
        val effectiveEndMs = windowEndMs.coerceAtLeast(0L)
        if (effectiveEndMs - safeStartMs < 200L) {
            return PatternPlan(emptyList(), 0, 0, 0L, 0L)
        }

        val slices = mutableListOf<PlannedSlice>()
        var cursorMs = safeStartMs
        var cycle = 0
        var playCount = 0
        var freezeCount = 0
        var totalOutMs = 0L

        val basePlayMs = (config.playSec * 1000f).roundToLong().coerceIn(500L, 6000L)
        val baseFreezeMs = (config.freezeSec * 1000f).roundToLong().coerceIn(0L, 3000L)
        val baseSkipMs = (config.skipSec * 1000f).roundToLong().coerceIn(0L, 6000L)
        val jitterFraction = config.randomJitterPct.coerceIn(0, 35) / 100f

        while (cursorMs + 150L < effectiveEndMs) {
            val cycleSpeed = if (config.alternateSpeedEnabled && cycle % 2 == 1) {
                config.alternateSpeed.coerceIn(0.70f, 1.40f)
            } else {
                config.speed.coerceIn(0.70f, 1.40f)
            }

            val j = if (jitterFraction > 0f) jitterSteps[cycle % jitterSteps.size] * jitterFraction else 0f
            val targetPlayMs = (basePlayMs * (1f + j)).roundToLong().coerceIn(400L, 6500L)
            val srcPlayMs = if (config.playIsOutputTime) {
                (targetPlayMs * cycleSpeed).roundToLong().coerceIn(350L, 7500L)
            } else {
                targetPlayMs
            }

            val freezeMs = if (baseFreezeMs >= 150L) {
                (baseFreezeMs * (1f - j * 0.6f)).roundToLong().coerceIn(150L, 3500L)
            } else {
                0L
            }
            val skipMs = if (baseSkipMs >= 100L) {
                (baseSkipMs * (1f + j * 0.7f)).roundToLong().coerceIn(100L, 6500L)
            } else {
                0L
            }

            val srcStart = cursorMs
            val srcEnd = (srcStart + srcPlayMs).coerceAtMost(effectiveEndMs)
            val actualSrcLen = srcEnd - srcStart
            if (actualSrcLen < 120L) break

            val playOutMs = (actualSrcLen.toDouble() / cycleSpeed.toDouble()).roundToLong().coerceAtLeast(100L)
            val camIdx = cycle % camZooms.size
            val baseZ = config.baseZoom.coerceIn(1.0f, 1.35f)
            val camZoom = if (config.dynamicCamera) baseZ * camZooms[camIdx] else baseZ
            val anchorX = if (config.dynamicCamera) camAnchorsX[camIdx] else 0.5f
            val anchorY = if (config.dynamicCamera) camAnchorsY[camIdx] else 0.5f
            val altTilt = if (config.alternateTilt) (if (cycle % 2 == 0) 0.9f else -0.9f) else 0f
            val totalTilt = (config.rotationDeg + altTilt).coerceIn(-6.0f, 6.0f)
            val drift = if (config.dynamicCamera) camDrifts[camIdx] else 0f

            slices += PlannedSlice(
                index = slices.size,
                kind = SliceKind.PLAY,
                srcStartMs = srcStart,
                srcEndMs = srcEnd,
                outDurationMs = playOutMs,
                speed = cycleSpeed,
                zoomStart = camZoom,
                zoomEnd = camZoom,
                anchorX = anchorX,
                anchorY = anchorY,
                tiltDeg = totalTilt,
                panDriftX = drift
            )
            playCount++
            totalOutMs += playOutMs

            if (freezeMs >= 150L) {
                val freezeTs = (srcEnd - 40L).coerceAtLeast(srcStart)
                val zLow = config.freezeZoomStart.coerceIn(1.0f, 1.35f)
                val zHigh = config.freezeZoomEnd.coerceIn(1.0f, 1.40f)
                val (fZoomStart, fZoomEnd, fPan) = when (config.freezeDirection) {
                    FreezeDirection.ZOOM_IN -> Triple(camZoom * zLow, camZoom * zHigh, 0f)
                    FreezeDirection.ZOOM_OUT -> Triple(camZoom * zHigh, camZoom * zLow, 0f)
                    FreezeDirection.PAN_ALT -> {
                        val zHold = camZoom * maxOf(zHigh, 1.08f)
                        val p = if (cycle % 2 == 0) 0.04f else -0.04f
                        Triple(zHold, zHold, p)
                    }
                }
                slices += PlannedSlice(
                    index = slices.size,
                    kind = SliceKind.FREEZE_ZOOM,
                    srcStartMs = freezeTs,
                    srcEndMs = freezeTs,
                    outDurationMs = freezeMs,
                    speed = 1.0f,
                    zoomStart = fZoomStart,
                    zoomEnd = fZoomEnd,
                    anchorX = anchorX,
                    anchorY = anchorY,
                    tiltDeg = totalTilt,
                    panDriftX = fPan
                )
                freezeCount++
                totalOutMs += freezeMs
            }

            cursorMs = srcEnd + skipMs
            cycle++
        }

        return PatternPlan(
            slices = slices,
            playCount = playCount,
            freezeCount = freezeCount,
            totalOutputMs = totalOutMs,
            sourceCoveredMs = (cursorMs.coerceAtMost(effectiveEndMs) - safeStartMs).coerceAtLeast(0L)
        )
    }
}
