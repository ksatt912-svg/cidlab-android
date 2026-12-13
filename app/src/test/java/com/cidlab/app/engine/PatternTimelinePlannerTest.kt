package com.cidlab.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PatternTimelinePlannerTest {

    @Test
    fun p01BaselineProducesExactPlayFreezeSkipCadence() {
        val p01 = CidPatternCatalog.presets.first { it.code == "P01" }
        val plan = PatternTimelinePlanner.buildPlan(
            sourceDurationMs = 15_000L,
            pattern = p01
        )
        // Cycle 0: play [0..2900], freeze @2860 (1000ms), skip 1000 -> next start 3900
        // Cycle 1: play [3900..6800], freeze @6760 (1000ms), skip 1000 -> next start 7800
        // Cycle 2: play [7800..10700], freeze @10660 (1000ms), skip 1000 -> next start 11700
        // Cycle 3: play [11700..14600], freeze @14560 (1000ms), skip 1000 -> next start 15600 (stop)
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

        val secondPlay = plan.slices[2]
        assertEquals(SliceKind.PLAY, secondPlay.kind)
        assertEquals(3900L, secondPlay.srcStartMs)
        assertEquals(6800L, secondPlay.srcEndMs)
    }

    @Test
    fun allCatalogPresetsGenerateValidNonEmptyPlans() {
        for (pattern in CidPatternCatalog.presets) {
            val plan = PatternTimelinePlanner.buildPlan(
                sourceDurationMs = 60_000L,
                pattern = pattern
            )
            assertTrue("Pattern ${pattern.code} should have slices", plan.slices.isNotEmpty())
            assertTrue("Pattern ${pattern.code} should have play clips", plan.playCount > 0)
            if (pattern.freezeMs > 0L) {
                assertTrue("Pattern ${pattern.code} should have freeze clips", plan.freezeCount > 0)
            } else {
                assertEquals("No-freeze pattern ${pattern.code}", 0, plan.freezeCount)
            }
            for (slice in plan.slices) {
                assertTrue("Slice outDuration > 0 for ${pattern.code}", slice.outDurationMs >= 100L)
                if (slice.kind == SliceKind.PLAY) {
                    assertTrue(
                        "Play slice output <= 3050ms for ${pattern.code} (got ${slice.outDurationMs})",
                        slice.outDurationMs <= 3050L
                    )
                }
            }
        }
    }

    @Test
    fun alternatingSpeedAlternatesAcrossCycles() {
        val p12 = CidPatternCatalog.presets.first { it.code == "P12" }
        val plan = PatternTimelinePlanner.buildPlan(sourceDurationMs = 20_000L, pattern = p12)
        val plays = plan.slices.filter { it.kind == SliceKind.PLAY }
        assertTrue(plays.size >= 3)
        assertEquals(0.85f, plays[0].speed, 0.001f)
        assertEquals(1.12f, plays[1].speed, 0.001f)
        assertEquals(0.85f, plays[2].speed, 0.001f)
    }
}
