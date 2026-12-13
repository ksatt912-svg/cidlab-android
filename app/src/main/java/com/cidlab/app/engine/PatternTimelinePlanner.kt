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
    private val randomPlayTable = longArrayOf(1900L, 2500L, 1750L, 2300L, 2100L, 2600L, 1850L, 2400L)
    private val randomFreezeTable = longArrayOf(800L, 1100L, 700L, 1000L, 900L, 1200L, 750L, 1050L)
    private val randomSkipTable = longArrayOf(700L, 1200L, 600L, 1000L, 850L, 1300L, 650L, 1100L)

    private val camZooms = floatArrayOf(1.04f, 1.10f, 1.06f, 1.12f, 1.05f, 1.09f)
    private val camAnchorsX = floatArrayOf(0.46f, 0.54f, 0.48f, 0.52f, 0.45f, 0.55f)
    private val camAnchorsY = floatArrayOf(0.48f, 0.52f, 0.50f, 0.47f, 0.53f, 0.50f)
    private val camTilts = floatArrayOf(-0.9f, 0.8f, -0.6f, 1.0f, -0.7f, 0.9f)
    private val camDrifts = floatArrayOf(0.014f, -0.014f, 0.010f, -0.012f, 0.012f, -0.010f)

    fun buildPlan(
        sourceDurationMs: Long,
        pattern: CidPattern,
        maxSourceWindowMs: Long = Long.MAX_VALUE
    ): PatternPlan {
        val effectiveEndMs = minOf(sourceDurationMs, maxSourceWindowMs).coerceAtLeast(0L)
        if (effectiveEndMs < 200L) {
            return PatternPlan(emptyList(), 0, 0, 0L, 0L)
        }

        val slices = mutableListOf<PlannedSlice>()
        var cursorMs = 0L
        var cycle = 0
        var playCount = 0
        var freezeCount = 0
        var totalOutMs = 0L

        while (cursorMs + 150L < effectiveEndMs) {
            val basePlayMs = if (pattern.randomRhythm) {
                randomPlayTable[cycle % randomPlayTable.size]
            } else {
                pattern.playSourceMs.coerceIn(500L, 5000L)
            }
            val baseFreezeMs = if (pattern.randomRhythm && pattern.freezeMs > 0L) {
                randomFreezeTable[cycle % randomFreezeTable.size]
            } else {
                pattern.freezeMs.coerceIn(0L, 3000L)
            }
            val baseSkipMs = if (pattern.randomRhythm && pattern.skipMs > 0L) {
                randomSkipTable[cycle % randomSkipTable.size]
            } else {
                pattern.skipMs.coerceIn(0L, 5000L)
            }

            val cycleSpeed = if (pattern.alternateSpeed != null && cycle % 2 == 1) {
                pattern.alternateSpeed.coerceIn(0.65f, 1.50f)
            } else {
                pattern.speed.coerceIn(0.65f, 1.50f)
            }

            val srcStart = cursorMs
            val srcEnd = (srcStart + basePlayMs).coerceAtMost(effectiveEndMs)
            val actualSrcLen = srcEnd - srcStart
            if (actualSrcLen < 120L) break

            val playOutMs = (actualSrcLen.toDouble() / cycleSpeed.toDouble()).roundToLong().coerceAtLeast(100L)
            val camIdx = cycle % camZooms.size
            val camZoom = if (pattern.dynamicCamera) camZooms[camIdx] else 1.0f
            val anchorX = if (pattern.dynamicCamera) camAnchorsX[camIdx] else 0.5f
            val anchorY = if (pattern.dynamicCamera) camAnchorsY[camIdx] else 0.5f
            val tilt = if (pattern.dynamicCamera) camTilts[camIdx] else 0.0f
            val drift = if (pattern.dynamicCamera) camDrifts[camIdx] else 0.0f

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
                tiltDeg = tilt,
                panDriftX = drift
            )
            playCount++
            totalOutMs += playOutMs

            // Freeze-Zoom on the last frame of this play segment
            if (baseFreezeMs >= 150L) {
                val freezeTs = (srcEnd - 40L).coerceAtLeast(srcStart)
                slices += PlannedSlice(
                    index = slices.size,
                    kind = SliceKind.FREEZE_ZOOM,
                    srcStartMs = freezeTs,
                    srcEndMs = freezeTs,
                    outDurationMs = baseFreezeMs,
                    speed = 1.0f,
                    zoomStart = camZoom * pattern.freezeZoomStart.coerceIn(1.0f, 1.30f),
                    zoomEnd = camZoom * pattern.freezeZoomEnd.coerceIn(1.0f, 1.40f),
                    anchorX = anchorX,
                    anchorY = anchorY,
                    tiltDeg = tilt,
                    panDriftX = 0f
                )
                freezeCount++
                totalOutMs += baseFreezeMs
            }

            // Advance source cursor past the played segment + frame skip
            cursorMs = srcEnd + baseSkipMs
            cycle++
        }

        return PatternPlan(
            slices = slices,
            playCount = playCount,
            freezeCount = freezeCount,
            totalOutputMs = totalOutMs,
            sourceCoveredMs = cursorMs.coerceAtMost(effectiveEndMs)
        )
    }
}
