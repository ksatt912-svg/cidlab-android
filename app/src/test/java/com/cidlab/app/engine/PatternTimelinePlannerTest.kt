package com.cidlab.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PatternTimelinePlannerTest {

    @Test
    fun baselineManualConfigProducesPlayFreezeSkipCadence() {
        val cfg = LabConfig(
            playSec = 2.9f,
            playIsOutputTime = false,
            freezeSec = 1.0f,
            skipSec = 1.0f,
            speed = 1.0f
        )
        val plan = PatternTimelinePlanner.buildPlan(sourceDurationMs = 15_000L, config = cfg)
        assertEquals(4, plan.playCount)
        assertEquals(4, plan.freezeCount)
        assertEquals(8, plan.slices.size)

        val firstPlay = plan.slices[0]
        assertEquals(SliceKind.PLAY, firstPlay.kind)
        assertEquals(0L, firstPlay.srcStartMs)
        assertEquals(2900L, firstPlay.srcEndMs)
        assertEquals(2900L, firstPlay.outDurationMs)

        val firstFreeze = plan.slices[1]
        assertEquals(SliceKind.FREEZE_ZOOM, firstFreeze.kind)
        assertEquals(1000L, firstFreeze.outDurationMs)
        assertTrue(firstFreeze.zoomEnd > firstFreeze.zoomStart)
    }

    @Test
    fun outputTimeModeLocksPlayOutputLengthAcrossSpeeds() {
        val cfg = LabConfig(
            playSec = 2.5f,
            playIsOutputTime = true,
            freezeSec = 0.0f,
            skipSec = 0.5f,
            speed = 0.75f,
            alternateSpeedEnabled = true,
            alternateSpeed = 1.25f
        )
        val plan = PatternTimelinePlanner.buildPlan(sourceDurationMs = 25_000L, config = cfg)
        val plays = plan.slices.filter { it.kind == SliceKind.PLAY }
        assertTrue(plays.size >= 3)
        assertEquals(0.75f, plays[0].speed, 0.001f)
        assertEquals(1.25f, plays[1].speed, 0.001f)
        assertTrue(plays[0].outDurationMs in 2450L..2550L)
        assertTrue(plays[1].outDurationMs in 2450L..2550L)
    }

    @Test
    fun zoomOutFreezeDirectionReversesZoomRange() {
        val cfg = LabConfig(
            playSec = 2.0f,
            freezeSec = 1.0f,
            freezeZoomStart = 1.02f,
            freezeZoomEnd = 1.20f,
            freezeDirection = FreezeDirection.ZOOM_OUT
        )
        val plan = PatternTimelinePlanner.buildPlan(sourceDurationMs = 10_000L, config = cfg)
        val freeze = plan.slices.first { it.kind == SliceKind.FREEZE_ZOOM }
        assertTrue(freeze.zoomStart > freeze.zoomEnd)
    }

    @Test
    fun cropMarginsAndDelogoBoxClampSafely() {
        val crop = CropMargins(left = 0.50f, right = 0.50f, top = -0.1f, bottom = 0.2f).clamped()
        assertTrue(crop.left + crop.right <= 0.781f)
        assertEquals(0f, crop.top, 0.001f)
        assertFalse(crop.isZero)

        val box = DelogoBox(x = 0.95f, y = 0.95f, w = 0.40f, h = 0.40f, strength = 2.0f).clamped()
        assertTrue(box.x + box.w <= 1.001f)
        assertTrue(box.y + box.h <= 1.001f)
        assertEquals(1.0f, box.strength, 0.001f)
    }

    @Test
    fun longVideoSplitsIntoSafeChunksKeepingPlayFreezePairsTogether() {
        val cfg = LabConfig(playSec = 2.7f, freezeSec = 1.5f, skipSec = 1.5f, speed = 0.70f)
        val plan = PatternTimelinePlanner.buildPlan(sourceDurationMs = 543_000L, config = cfg)
        assertTrue("9-minute video should have > 200 slices", plan.slices.size > 200)
        val chunks = PatternVideoRenderer.splitSlicesIntoChunks(plan.slices, maxSlicesPerChunk = 20)
        assertTrue("Should split into multiple chunks", chunks.size >= 10)
        assertEquals(plan.slices.size, chunks.sumOf { it.size })
        chunks.forEach { chunk ->
            assertTrue(chunk.size in 1..20)
            assertEquals("Each chunk should start with PLAY", SliceKind.PLAY, chunk.first().kind)
        }
    }

    @Test
    fun dynamicCameraAppliesBaseZoomWithoutUnrequestedTilt() {
        val cfg = LabConfig(
            playSec = 2.0f,
            freezeSec = 1.0f,
            baseZoom = 1.10f,
            dynamicCamera = true,
            rotationDeg = 0f,
            alternateTilt = false
        )
        val plan = PatternTimelinePlanner.buildPlan(sourceDurationMs = 15_000L, config = cfg)
        assertTrue(plan.slices.isNotEmpty())
        plan.slices.forEach { s ->
            assertEquals("No tilt unless requested", 0f, s.tiltDeg, 0.001f)
            assertTrue("Base zoom should be applied", s.zoomStart >= 1.10f)
        }
    }

    @Test
    fun startOffsetShiftsPlannedSlicesCleanly() {
        val cfg = LabConfig(playSec = 2.0f, playIsOutputTime = true, freezeSec = 0.8f, skipSec = 2.0f, speed = 1.0f)
        val plan = PatternTimelinePlanner.buildPlan(
            sourceDurationMs = 120_000L,
            config = cfg,
            maxSourceWindowMs = 30_000L,
            startOffsetMs = 30_000L
        )
        assertTrue(plan.slices.isNotEmpty())
        assertEquals(30_000L, plan.slices.first().srcStartMs)
        assertTrue(plan.slices.last().srcEndMs <= 60_000L)
    }
}
