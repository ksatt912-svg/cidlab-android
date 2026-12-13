package com.cidlab.app.engine

data class CidPattern(
    val id: String,
    val code: String,
    val title: String,
    val subtitle: String,
    val playSourceMs: Long,
    val freezeMs: Long,
    val skipMs: Long,
    val speed: Float = 1.0f,
    val alternateSpeed: Float? = null,
    val freezeZoomStart: Float = 1.0f,
    val freezeZoomEnd: Float = 1.12f,
    val mirrorHorizontal: Boolean = false,
    val dynamicCamera: Boolean = false,
    val colorAndCrop: Boolean = false,
    val randomRhythm: Boolean = false
) {
    fun fileTag(): String {
        val playS = "%.1f".format(playSourceMs / 1000.0)
        val frzS = "%.1f".format(freezeMs / 1000.0)
        val skipS = "%.1f".format(skipMs / 1000.0)
        val spdTag = if (alternateSpeed != null) {
            "alt${"%.2f".format(speed)}_${"%.2f".format(alternateSpeed)}"
        } else {
            "${"%.2f".format(speed)}x"
        }
        return "${code}_p${playS}_f${frzS}_s${skipS}_${spdTag}"
    }
}

object CidPatternCatalog {
    val presets: List<CidPattern> = listOf(
        CidPattern(
            id = "p01_29_10_10",
            code = "P01",
            title = "2.9s Play → 1.0s Freeze-Zoom → 1.0s Skip",
            subtitle = "Baseline: မူရင်း 2.9s ပြ + 1s zoom-in ရပ် + 1s ကျော်",
            playSourceMs = 2900L,
            freezeMs = 1000L,
            skipMs = 1000L,
            speed = 1.0f
        ),
        CidPattern(
            id = "p02_29_10_05",
            code = "P02",
            title = "2.9s Play → 1.0s Freeze-Zoom → 0.5s Skip",
            subtitle = "Skip တိုတို (0.5s) နဲ့ စမ်းကြည့်မယ်",
            playSourceMs = 2900L,
            freezeMs = 1000L,
            skipMs = 500L,
            speed = 1.0f
        ),
        CidPattern(
            id = "p03_29_10_15",
            code = "P03",
            title = "2.9s Play → 1.0s Freeze-Zoom → 1.5s Skip",
            subtitle = "Skip ရှည်ရှည် (1.5s) နဲ့ ဖြတ်ကျော်မယ်",
            playSourceMs = 2900L,
            freezeMs = 1000L,
            skipMs = 1500L,
            speed = 1.0f
        ),
        CidPattern(
            id = "p04_25_10_10",
            code = "P04",
            title = "2.5s Play → 1.0s Freeze-Zoom → 1.0s Skip",
            subtitle = "3s အောက် သေချာအောင် 2.5s ပဲ ပြမယ်",
            playSourceMs = 2500L,
            freezeMs = 1000L,
            skipMs = 1000L,
            speed = 1.0f
        ),
        CidPattern(
            id = "p05_20_08_08",
            code = "P05",
            title = "2.0s Play → 0.8s Freeze-Zoom → 0.8s Skip",
            subtitle = "တိုတိုမြန်မြန် 2.0s ဖြတ်ပုံစံ",
            playSourceMs = 2000L,
            freezeMs = 800L,
            skipMs = 800L,
            speed = 1.0f
        ),
        CidPattern(
            id = "p06_slow085",
            code = "P06",
            title = "0.85x Slow (2.45s→2.9s) + 1.0s Freeze + 1.0s Skip",
            subtitle = "Speed 0.85x နှေးပြီး output 2.9s အတွင်း ထိန်းမယ်",
            playSourceMs = 2450L,
            freezeMs = 1000L,
            skipMs = 1000L,
            speed = 0.85f
        ),
        CidPattern(
            id = "p07_slow075",
            code = "P07",
            title = "0.75x Slow (2.15s→2.9s) + 1.0s Freeze + 1.0s Skip",
            subtitle = "Speed 0.75x slow-mo + freeze zoom + skip",
            playSourceMs = 2150L,
            freezeMs = 1000L,
            skipMs = 1000L,
            speed = 0.75f
        ),
        CidPattern(
            id = "p08_fast112",
            code = "P08",
            title = "1.12x Fast (2.9s→2.6s) + 1.0s Freeze + 1.0s Skip",
            subtitle = "Speed 1.12x နည်းနည်းမြန် + freeze zoom + skip",
            playSourceMs = 2900L,
            freezeMs = 1000L,
            skipMs = 1000L,
            speed = 1.12f
        ),
        CidPattern(
            id = "p09_mirror",
            code = "P09",
            title = "2.9s Play + Freeze + Skip + Mirror (Flip)",
            subtitle = "ဘယ်ညာလှန် (Mirror) + 2.9s play / 1s freeze / 1s skip",
            playSourceMs = 2900L,
            freezeMs = 1000L,
            skipMs = 1000L,
            speed = 1.0f,
            mirrorHorizontal = true
        ),
        CidPattern(
            id = "p10_dyncam",
            code = "P10",
            title = "2.9s Play + Freeze + Skip + Dynamic Camera",
            subtitle = "Clip တိုင်း Zoom / Pan / Micro-Tilt အလှည့်ကျ ပြောင်းမယ်",
            playSourceMs = 2900L,
            freezeMs = 1000L,
            skipMs = 1000L,
            speed = 1.0f,
            dynamicCamera = true
        ),
        CidPattern(
            id = "p11_color_crop",
            code = "P11",
            title = "2.9s Play + Freeze + Skip + Color & 6% Crop",
            subtitle = "အရောင် + 6% crop ပြောင်းပြီး visual hash ဖျက်မယ်",
            playSourceMs = 2900L,
            freezeMs = 1000L,
            skipMs = 1000L,
            speed = 1.0f,
            colorAndCrop = true
        ),
        CidPattern(
            id = "p12_alt_speed",
            code = "P12",
            title = "Alt Speed (0.85x / 1.12x) + Freeze + Skip",
            subtitle = "တစ်လှည့် 0.85x၊ နောက်တစ်လှည့် 1.12x ပြောင်းသွားမယ်",
            playSourceMs = 2450L,
            freezeMs = 1000L,
            skipMs = 1000L,
            speed = 0.85f,
            alternateSpeed = 1.12f
        ),
        CidPattern(
            id = "p13_random",
            code = "P13",
            title = "Random Rhythm (1.8–2.8s) + Freeze + Skip",
            subtitle = "အချိန်ပုံသေမဟုတ်ဘဲ 1.8–2.8s အပြောင်းအလဲ ဖြတ်မယ်",
            playSourceMs = 2400L,
            freezeMs = 900L,
            skipMs = 900L,
            speed = 0.90f,
            randomRhythm = true
        ),
        CidPattern(
            id = "p14_full_shield",
            code = "P14",
            title = "Full Shield Combo (All Effects)",
            subtitle = "Alt Speed + 2.4s + Freeze-Zoom + Skip + Mirror + Cam + Color",
            playSourceMs = 2200L,
            freezeMs = 900L,
            skipMs = 900L,
            speed = 0.85f,
            alternateSpeed = 1.12f,
            freezeZoomStart = 1.02f,
            freezeZoomEnd = 1.16f,
            mirrorHorizontal = true,
            dynamicCamera = true,
            colorAndCrop = true
        ),
        CidPattern(
            id = "p15_jumpcut_only",
            code = "P15",
            title = "Control: 2.5s Play → 1.0s Skip (No Freeze)",
            subtitle = "Freeze မထည့်ဘဲ Jump-Cut သီးသန့် ရ/မရ ယှဉ်စမ်းမယ်",
            playSourceMs = 2500L,
            freezeMs = 0L,
            skipMs = 1000L,
            speed = 1.0f
        )
    )
}
