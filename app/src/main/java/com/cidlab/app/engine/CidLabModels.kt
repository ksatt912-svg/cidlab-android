package com.cidlab.app.engine

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class DelogoMode(val id: Int, val label: String) {
    TRUE_DELOGO(0, "Delogo Blend"),
    GAUSSIAN_BLUR(1, "Gaussian Blur"),
    MOSAIC(2, "Mosaic / Pixel");

    companion object {
        fun fromId(id: Int): DelogoMode = entries.firstOrNull { it.id == id } ?: TRUE_DELOGO
    }
}

data class DelogoBox(
    val id: String = UUID.randomUUID().toString().take(8),
    val x: Float = 0.05f,
    val y: Float = 0.05f,
    val w: Float = 0.25f,
    val h: Float = 0.12f,
    val mode: DelogoMode = DelogoMode.TRUE_DELOGO,
    val strength: Float = 0.85f,
    val feather: Float = 0.15f
) {
    fun clamped(): DelogoBox {
        val cw = w.coerceIn(0.04f, 0.95f)
        val ch = h.coerceIn(0.04f, 0.95f)
        val cx = x.coerceIn(0.0f, (1.0f - cw).coerceAtLeast(0.0f))
        val cy = y.coerceIn(0.0f, (1.0f - ch).coerceAtLeast(0.0f))
        return copy(
            x = cx,
            y = cy,
            w = cw,
            h = ch,
            strength = strength.coerceIn(0.1f, 1.0f),
            feather = feather.coerceIn(0.0f, 0.5f)
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("x", x.toDouble())
        put("y", y.toDouble())
        put("w", w.toDouble())
        put("h", h.toDouble())
        put("mode", mode.name)
        put("strength", strength.toDouble())
        put("feather", feather.toDouble())
    }

    companion object {
        fun fromJson(obj: JSONObject): DelogoBox = DelogoBox(
            id = obj.optString("id", UUID.randomUUID().toString().take(8)),
            x = obj.optDouble("x", 0.05).toFloat(),
            y = obj.optDouble("y", 0.05).toFloat(),
            w = obj.optDouble("w", 0.25).toFloat(),
            h = obj.optDouble("h", 0.12).toFloat(),
            mode = runCatching { DelogoMode.valueOf(obj.optString("mode")) }.getOrDefault(DelogoMode.TRUE_DELOGO),
            strength = obj.optDouble("strength", 0.85).toFloat(),
            feather = obj.optDouble("feather", 0.15).toFloat()
        ).clamped()
    }
}

enum class AspectRatioOption(val label: String, val ratioW: Float, val ratioH: Float) {
    ORIGINAL("Original", 0f, 0f),
    RATIO_16_9("16:9", 16f, 9f),
    RATIO_9_16("9:16", 9f, 16f),
    RATIO_1_1("1:1", 1f, 1f),
    RATIO_4_5("4:5", 4f, 5f),
    RATIO_4_3("4:3", 4f, 3f),
    CUSTOM("Custom", 9f, 16f)
}

enum class RatioFitMode(val label: String) {
    FILL_CROP("Fill & Crop"),
    BLUR_BG("Blur Background"),
    BLACK_BARS("Black Bars")
}

enum class FreezeDirection(val label: String) {
    ZOOM_IN("Zoom In"),
    ZOOM_OUT("Zoom Out"),
    PAN_ALT("Pan Left/Right")
}

data class CropMargins(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 0f,
    val bottom: Float = 0f
) {
    fun clamped(): CropMargins {
        var l = left.coerceIn(0f, 0.42f)
        var r = right.coerceIn(0f, 0.42f)
        if (l + r > 0.78f) {
            val scale = 0.78f / (l + r)
            l *= scale
            r *= scale
        }
        var t = top.coerceIn(0f, 0.42f)
        var b = bottom.coerceIn(0f, 0.42f)
        if (t + b > 0.78f) {
            val scale = 0.78f / (t + b)
            t *= scale
            b *= scale
        }
        return CropMargins(l, t, r, b)
    }

    val isZero: Boolean
        get() = left < 0.002f && top < 0.002f && right < 0.002f && bottom < 0.002f

    fun toJson(): JSONObject = JSONObject().apply {
        put("left", left.toDouble())
        put("top", top.toDouble())
        put("right", right.toDouble())
        put("bottom", bottom.toDouble())
    }

    companion object {
        fun fromJson(obj: JSONObject?): CropMargins {
            if (obj == null) return CropMargins()
            return CropMargins(
                left = obj.optDouble("left", 0.0).toFloat(),
                top = obj.optDouble("top", 0.0).toFloat(),
                right = obj.optDouble("right", 0.0).toFloat(),
                bottom = obj.optDouble("bottom", 0.0).toFloat()
            ).clamped()
        }
    }
}

data class LabConfig(
    // Timeline & Freeze & Speed
    val playSec: Float = 2.0f,
    val playIsOutputTime: Boolean = true,
    val freezeSec: Float = 1.0f,
    val freezeZoomStart: Float = 1.00f,
    val freezeZoomEnd: Float = 1.12f,
    val freezeDirection: FreezeDirection = FreezeDirection.ZOOM_IN,
    val skipSec: Float = 1.5f,
    val targetFps: Int = 0, // 0 = Original, or 20 / 15 / 12 / 10
    val speed: Float = 1.0f,
    val alternateSpeedEnabled: Boolean = false,
    val alternateSpeed: Float = 1.12f,
    val randomJitterPct: Int = 0,

    // Camera & Geometry
    val mirrorHorizontal: Boolean = false,
    val baseZoom: Float = 1.0f,
    val squeezeX: Float = 1.0f,
    val rotationDeg: Float = 0f,
    val alternateTilt: Boolean = false,
    val dynamicCamera: Boolean = false,

    // Color & Texture & Frame
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val hueDeg: Float = 0f,
    val microGrain: Float = 0f,
    val vignette: Float = 0f,
    val borderInsetPct: Float = 0f,
    val cardInsetPct: Float = 0f,
    val overlayShimmer: Float = 0f,

    // StudioMax V3 Clean Card + Temporal Blend + Cross-Dissolve
    val v3InsetEnabled: Boolean = false,
    val v3CardScale: Float = 0.86f,
    val v3TemporalBlend: Float = 0.15f,
    val v3DissolveMs: Int = 180,
    val v3MicroGrid: Float = 0.022f,

    // Crop & Aspect Ratio
    val aspectRatio: AspectRatioOption = AspectRatioOption.ORIGINAL,
    val customRatioW: Float = 9f,
    val customRatioH: Float = 16f,
    val fitMode: RatioFitMode = RatioFitMode.FILL_CROP,
    val cropMargins: CropMargins = CropMargins(),

    // Delogo Blur Boxes
    val delogoBoxes: List<DelogoBox> = emptyList()
) {
    fun fileTag(nameHint: String = "LAB"): String {
        val cleanHint = nameHint.trim()
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .take(14)
            .ifBlank { "LAB" }
        val spdTag = if (alternateSpeedEnabled) {
            "a${"%.2f".format(speed)}_${"%.2f".format(alternateSpeed)}"
        } else {
            "${"%.2f".format(speed)}x"
        }
        val fpsTag = if (targetFps > 0) "_${targetFps}fps" else ""
        val v3Tag = if (v3InsetEnabled) "_v3" else ""
        val blurTag = if (delogoBoxes.isNotEmpty()) "_delogo${delogoBoxes.size}" else ""
        return "${cleanHint}_p${"%.1f".format(playSec)}_f${"%.1f".format(freezeSec)}_s${"%.1f".format(skipSec)}_${spdTag}${fpsTag}${v3Tag}${blurTag}"
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("playSec", playSec.toDouble())
        put("playIsOutputTime", playIsOutputTime)
        put("freezeSec", freezeSec.toDouble())
        put("freezeZoomStart", freezeZoomStart.toDouble())
        put("freezeZoomEnd", freezeZoomEnd.toDouble())
        put("freezeDirection", freezeDirection.name)
        put("skipSec", skipSec.toDouble())
        put("targetFps", targetFps)
        put("speed", speed.toDouble())
        put("alternateSpeedEnabled", alternateSpeedEnabled)
        put("alternateSpeed", alternateSpeed.toDouble())
        put("randomJitterPct", randomJitterPct)
        put("mirrorHorizontal", mirrorHorizontal)
        put("baseZoom", baseZoom.toDouble())
        put("squeezeX", squeezeX.toDouble())
        put("rotationDeg", rotationDeg.toDouble())
        put("alternateTilt", alternateTilt)
        put("dynamicCamera", dynamicCamera)
        put("brightness", brightness.toDouble())
        put("contrast", contrast.toDouble())
        put("saturation", saturation.toDouble())
        put("hueDeg", hueDeg.toDouble())
        put("microGrain", microGrain.toDouble())
        put("vignette", vignette.toDouble())
        put("borderInsetPct", borderInsetPct.toDouble())
        put("cardInsetPct", cardInsetPct.toDouble())
        put("overlayShimmer", overlayShimmer.toDouble())
        put("v3InsetEnabled", v3InsetEnabled)
        put("v3CardScale", v3CardScale.toDouble())
        put("v3TemporalBlend", v3TemporalBlend.toDouble())
        put("v3DissolveMs", v3DissolveMs)
        put("v3MicroGrid", v3MicroGrid.toDouble())
        put("aspectRatio", aspectRatio.name)
        put("customRatioW", customRatioW.toDouble())
        put("customRatioH", customRatioH.toDouble())
        put("fitMode", fitMode.name)
        put("cropMargins", cropMargins.toJson())
        put("delogoBoxes", JSONArray().apply {
            delogoBoxes.forEach { put(it.toJson()) }
        })
    }

    companion object {
        fun fromJson(obj: JSONObject): LabConfig {
            val boxesArr = obj.optJSONArray("delogoBoxes")
            val boxes = buildList {
                if (boxesArr != null) {
                    for (i in 0 until boxesArr.length()) {
                        boxesArr.optJSONObject(i)?.let { add(DelogoBox.fromJson(it)) }
                    }
                }
            }
            return LabConfig(
                playSec = obj.optDouble("playSec", 2.0).toFloat().coerceIn(0.5f, 6.0f),
                playIsOutputTime = obj.optBoolean("playIsOutputTime", true),
                freezeSec = obj.optDouble("freezeSec", 1.0).toFloat().coerceIn(0f, 3.0f),
                freezeZoomStart = obj.optDouble("freezeZoomStart", 1.0).toFloat().coerceIn(1.0f, 1.35f),
                freezeZoomEnd = obj.optDouble("freezeZoomEnd", 1.12).toFloat().coerceIn(1.0f, 1.40f),
                freezeDirection = runCatching { FreezeDirection.valueOf(obj.optString("freezeDirection")) }
                    .getOrDefault(FreezeDirection.ZOOM_IN),
                skipSec = obj.optDouble("skipSec", 1.5).toFloat().coerceIn(0f, 6.0f),
                targetFps = obj.optInt("targetFps", 0).coerceIn(0, 60),
                speed = obj.optDouble("speed", 1.0).toFloat().coerceIn(0.70f, 1.40f),
                alternateSpeedEnabled = obj.optBoolean("alternateSpeedEnabled", false),
                alternateSpeed = obj.optDouble("alternateSpeed", 1.12).toFloat().coerceIn(0.70f, 1.40f),
                randomJitterPct = obj.optInt("randomJitterPct", 0).coerceIn(0, 35),
                mirrorHorizontal = obj.optBoolean("mirrorHorizontal", false),
                baseZoom = obj.optDouble("baseZoom", 1.0).toFloat().coerceIn(1.0f, 1.35f),
                squeezeX = obj.optDouble("squeezeX", 1.0).toFloat().coerceIn(0.90f, 1.10f),
                rotationDeg = obj.optDouble("rotationDeg", 0.0).toFloat().coerceIn(-5f, 5f),
                alternateTilt = obj.optBoolean("alternateTilt", false),
                dynamicCamera = obj.optBoolean("dynamicCamera", false),
                brightness = obj.optDouble("brightness", 0.0).toFloat().coerceIn(-0.30f, 0.30f),
                contrast = obj.optDouble("contrast", 0.0).toFloat().coerceIn(-0.30f, 0.30f),
                saturation = obj.optDouble("saturation", 0.0).toFloat().coerceIn(-40f, 40f),
                hueDeg = obj.optDouble("hueDeg", 0.0).toFloat().coerceIn(-30f, 30f),
                microGrain = obj.optDouble("microGrain", 0.0).toFloat().coerceIn(0f, 0.12f),
                vignette = obj.optDouble("vignette", 0.0).toFloat().coerceIn(0f, 0.8f),
                borderInsetPct = obj.optDouble("borderInsetPct", 0.0).toFloat().coerceIn(0f, 0.12f),
                cardInsetPct = obj.optDouble("cardInsetPct", 0.0).toFloat().coerceIn(0f, 0.24f),
                overlayShimmer = obj.optDouble("overlayShimmer", 0.0).toFloat().coerceIn(0f, 1.0f),
                v3InsetEnabled = obj.optBoolean("v3InsetEnabled", false),
                v3CardScale = obj.optDouble("v3CardScale", 0.86).toFloat().coerceIn(0.76f, 0.94f),
                v3TemporalBlend = obj.optDouble("v3TemporalBlend", 0.15).toFloat().coerceIn(0f, 0.30f),
                v3DissolveMs = obj.optInt("v3DissolveMs", 180).coerceIn(0, 300),
                v3MicroGrid = obj.optDouble("v3MicroGrid", 0.022).toFloat().coerceIn(0f, 0.05f),
                aspectRatio = runCatching { AspectRatioOption.valueOf(obj.optString("aspectRatio")) }
                    .getOrDefault(AspectRatioOption.ORIGINAL),
                customRatioW = obj.optDouble("customRatioW", 9.0).toFloat().coerceIn(1f, 32f),
                customRatioH = obj.optDouble("customRatioH", 16.0).toFloat().coerceIn(1f, 32f),
                fitMode = runCatching { RatioFitMode.valueOf(obj.optString("fitMode")) }
                    .getOrDefault(RatioFitMode.FILL_CROP),
                cropMargins = CropMargins.fromJson(obj.optJSONObject("cropMargins")),
                delogoBoxes = boxes
            )
        }
    }
}

data class SavedPreset(
    val id: String,
    val name: String,
    val config: LabConfig,
    val isBuiltIn: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("config", config.toJson())
        put("isBuiltIn", isBuiltIn)
    }

    companion object {
        fun fromJson(obj: JSONObject): SavedPreset = SavedPreset(
            id = obj.optString("id", UUID.randomUUID().toString().take(8)),
            name = obj.optString("name", "Preset"),
            config = obj.optJSONObject("config")?.let { LabConfig.fromJson(it) } ?: LabConfig(),
            isBuiltIn = obj.optBoolean("isBuiltIn", false)
        )
    }
}
