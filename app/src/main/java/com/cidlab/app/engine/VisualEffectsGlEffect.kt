package com.cidlab.app.engine

import android.content.Context
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import kotlin.math.abs

@OptIn(UnstableApi::class)
class AspectBlurBackdropGlEffect(
    private val targetWidth: Int,
    private val targetHeight: Int
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return AspectBlurBackdropShaderProgram(
            useHdr = useHdr,
            targetWidth = ((targetWidth / 2) * 2).coerceAtLeast(240),
            targetHeight = ((targetHeight / 2) * 2).coerceAtLeast(240)
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean {
        if (inputWidth <= 0 || inputHeight <= 0) return false
        val inAspect = inputWidth.toFloat() / inputHeight.toFloat()
        val outAspect = targetWidth.toFloat() / targetHeight.toFloat()
        return abs(inAspect - outAspect) < 0.02f &&
            inputWidth == ((targetWidth / 2) * 2) &&
            inputHeight == ((targetHeight / 2) * 2)
    }
}

@OptIn(UnstableApi::class)
private class AspectBlurBackdropShaderProgram(
    useHdr: Boolean,
    private val targetWidth: Int,
    private val targetHeight: Int
) : BaseGlShaderProgram(useHdr, 1) {

    private val glProgram: GlProgram
    private var inWidth: Int = 1280
    private var inHeight: Int = 720

    init {
        try {
            glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            glProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        inWidth = inputWidth.coerceAtLeast(1)
        inHeight = inputHeight.coerceAtLeast(1)
        return Size(targetWidth, targetHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val inAspect = inWidth.toFloat() / inHeight.toFloat()
        val outAspect = targetWidth.toFloat() / targetHeight.toFloat()
        val fgSizeX: Float
        val fgSizeY: Float
        if (inAspect > outAspect) {
            fgSizeX = 1.0f
            fgSizeY = (outAspect / inAspect).coerceIn(0.1f, 1.0f)
        } else {
            fgSizeX = (inAspect / outAspect).coerceIn(0.1f, 1.0f)
            fgSizeY = 1.0f
        }
        val bgScaleX = if (inAspect > outAspect) outAspect / inAspect else 1.0f
        val bgScaleY = if (inAspect > outAspect) 1.0f else inAspect / outAspect

        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setFloatsUniform("uOutResolution", floatArrayOf(targetWidth.toFloat(), targetHeight.toFloat()))
            glProgram.setFloatsUniform("uFgSize", floatArrayOf(fgSizeX, fgSizeY))
            glProgram.setFloatsUniform("uBgScale", floatArrayOf(bgScaleX, bgScaleY))
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    companion object {
        private const val VERTEX_SHADER = """
attribute vec4 aFramePosition;
varying vec2 vTexSamplingCoord;
void main() {
    gl_Position = aFramePosition;
    vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
}
"""
        private const val FRAGMENT_SHADER = """
precision mediump float;
uniform sampler2D uTexSampler;
uniform vec2 uOutResolution;
uniform vec2 uFgSize;
uniform vec2 uBgScale;
varying vec2 vTexSamplingCoord;

vec2 clampUv(vec2 uv) {
    return clamp(uv, vec2(0.001), vec2(0.999));
}

vec3 sampleBlurBg(vec2 uv, vec2 texel) {
    float rad = 18.0;
    vec2 r1 = texel * (rad * 0.45);
    vec2 r2 = texel * rad;
    vec3 sum = texture2D(uTexSampler, clampUv(uv)).rgb * 0.16;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( r1.x,  r1.y))).rgb * 0.09;
    sum += texture2D(uTexSampler, clampUv(uv + vec2(-r1.x,  r1.y))).rgb * 0.09;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( r1.x, -r1.y))).rgb * 0.09;
    sum += texture2D(uTexSampler, clampUv(uv + vec2(-r1.x, -r1.y))).rgb * 0.09;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( r2.x,  0.0))).rgb * 0.06;
    sum += texture2D(uTexSampler, clampUv(uv + vec2(-r2.x,  0.0))).rgb * 0.06;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( 0.0,  r2.y))).rgb * 0.06;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( 0.0, -r2.y))).rgb * 0.06;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( r2.x * 0.707,  r2.y * 0.707))).rgb * 0.06;
    sum += texture2D(uTexSampler, clampUv(uv + vec2(-r2.x * 0.707,  r2.y * 0.707))).rgb * 0.06;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( r2.x * 0.707, -r2.y * 0.707))).rgb * 0.06;
    sum += texture2D(uTexSampler, clampUv(uv + vec2(-r2.x * 0.707, -r2.y * 0.707))).rgb * 0.06;
    return sum * 0.74;
}

void main() {
    vec2 uv = vTexSamplingCoord;
    vec2 fgMin = 0.5 - uFgSize * 0.5;
    vec2 fgMax = 0.5 + uFgSize * 0.5;

    if (uv.x >= fgMin.x && uv.x <= fgMax.x && uv.y >= fgMin.y && uv.y <= fgMax.y) {
        vec2 fgUv = (uv - fgMin) / max(uFgSize, vec2(0.001));
        gl_FragColor = vec4(texture2D(uTexSampler, clampUv(fgUv)).rgb, 1.0);
    } else {
        vec2 bgUv = (uv - 0.5) * uBgScale + 0.5;
        vec2 texel = 1.0 / max(uOutResolution, vec2(1.0));
        gl_FragColor = vec4(sampleBlurBg(bgUv, texel), 1.0);
    }
}
"""
    }
}

@OptIn(UnstableApi::class)
class VisualPostGlEffect(
    private val brightness: Float = 0f,
    private val microGrain: Float = 0f,
    private val vignette: Float = 0f,
    private val borderInsetPct: Float = 0f
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return VisualPostShaderProgram(
            useHdr = useHdr,
            brightness = brightness.coerceIn(-0.35f, 0.35f),
            microGrain = microGrain.coerceIn(0f, 0.15f),
            vignette = vignette.coerceIn(0f, 0.85f),
            borderInsetPct = borderInsetPct.coerceIn(0f, 0.15f)
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
        abs(brightness) < 0.005f &&
            microGrain < 0.003f &&
            vignette < 0.005f &&
            borderInsetPct < 0.003f
}

@OptIn(UnstableApi::class)
private class VisualPostShaderProgram(
    useHdr: Boolean,
    private val brightness: Float,
    private val microGrain: Float,
    private val vignette: Float,
    private val borderInsetPct: Float
) : BaseGlShaderProgram(useHdr, 1) {

    private val glProgram: GlProgram
    private var frameWidth: Int = 1280
    private var frameHeight: Int = 720

    init {
        try {
            glProgram = GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            glProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        frameWidth = inputWidth.coerceAtLeast(1)
        frameHeight = inputHeight.coerceAtLeast(1)
        return Size(frameWidth, frameHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val timeSeed = ((presentationTimeUs / 1_000L) % 10_000L) * 0.001f
        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setFloatsUniform("uResolution", floatArrayOf(frameWidth.toFloat(), frameHeight.toFloat()))
            glProgram.setFloatsUniform("uParams", floatArrayOf(brightness, microGrain, vignette, borderInsetPct))
            glProgram.setFloatsUniform("uTime", floatArrayOf(timeSeed, 0f))
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    companion object {
        private const val VERTEX_SHADER = """
attribute vec4 aFramePosition;
varying vec2 vTexSamplingCoord;
void main() {
    gl_Position = aFramePosition;
    vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
}
"""
        private const val FRAGMENT_SHADER = """
precision mediump float;
uniform sampler2D uTexSampler;
uniform vec2 uResolution;
uniform vec4 uParams; // x=brightness, y=microGrain, z=vignette, w=borderInsetPct
uniform vec2 uTime;
varying vec2 vTexSamplingCoord;

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

void main() {
    vec2 uv = vTexSamplingCoord;
    float inset = uParams.w;
    vec3 col;

    if (inset > 0.003) {
        if (uv.x < inset || uv.x > 1.0 - inset || uv.y < inset || uv.y > 1.0 - inset) {
            col = vec3(0.06, 0.07, 0.09);
        } else {
            vec2 innerUv = (uv - inset) / max(0.01, 1.0 - 2.0 * inset);
            col = texture2D(uTexSampler, clamp(innerUv, vec2(0.001), vec2(0.999))).rgb;
        }
    } else {
        col = texture2D(uTexSampler, clamp(uv, vec2(0.001), vec2(0.999))).rgb;
    }

    // Brightness
    col = clamp(col + uParams.x, 0.0, 1.0);

    // Vignette
    if (uParams.z > 0.005) {
        float dist = length(uv - 0.5) * 1.414;
        float vig = 1.0 - uParams.z * pow(dist, 2.0);
        col *= clamp(vig, 0.2, 1.0);
    }

    // Micro-grain
    if (uParams.y > 0.003) {
        float n = hash12(gl_FragCoord.xy + vec2(uTime.x * 17.3, uTime.x * 31.7));
        col = clamp(col + (n - 0.5) * uParams.y, 0.0, 1.0);
    }

    gl_FragColor = vec4(col, 1.0);
}
"""
    }
}
