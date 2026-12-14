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
import kotlin.math.PI
import kotlin.math.sin

data class V3DynamicInsetSpec(
    val minInsetScale: Float = 0.83f,
    val maxInsetScale: Float = 0.89f,
    val breathPeriodSec: Float = 14.0f,
    val cornerRadius: Float = 0.036f,
    val borderWidth: Float = 0.011f,
    val blurRadiusPx: Float = 18.0f,
    val bgZoom: Float = 1.18f,
    val bgBrightnessMul: Float = 0.68f,
    val bgDarkOffset: Float = 0.04f,
    val bgSaturation: Float = 0.55f,
    val vignetteStrength: Float = 0.19f,
    val microGridStrength: Float = 0.022f,
    val microGrainStrength: Float = 0.024f,
    val temporalBlendStrength: Float = 0.15f,
    val dissolveDurationUs: Long = 180_000L,
    val brightnessOffset: Float = 0.0f
) {
    fun breathingInsetScale(presentationTimeUs: Long): Float {
        val lo = minOf(minInsetScale, maxInsetScale)
        val hi = maxOf(minInsetScale, maxInsetScale)
        val sec = presentationTimeUs.coerceAtLeast(0L) / 1_000_000.0
        val period = breathPeriodSec.coerceAtLeast(1.0f).toDouble()
        val phase = 2.0 * PI * (sec / period)
        val wave = 0.5 + 0.5 * sin(phase)
        return (lo + (hi - lo) * wave.toFloat()).coerceIn(lo, hi)
    }

    fun computeDissolveWeight(presentationTimeUs: Long, dissolveStartUs: Long): Float {
        if (dissolveDurationUs <= 0L || dissolveStartUs < 0L) return 0.0f
        val elapsed = presentationTimeUs - dissolveStartUs
        if (elapsed <= 0L) return 1.0f
        if (elapsed >= dissolveDurationUs) return 0.0f
        val t = (elapsed.toFloat() / dissolveDurationUs.toFloat()).coerceIn(0.0f, 1.0f)
        val smooth = t * t * (3.0f - 2.0f * t)
        return (1.0f - smooth).coerceIn(0.0f, 1.0f)
    }
}

@OptIn(UnstableApi::class)
class V3DynamicInsetGlEffect(
    private val spec: V3DynamicInsetSpec,
    private val clipBoundaryOutUs: LongArray = LongArray(0)
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return V3DynamicInsetShaderProgram(useHdr, spec, clipBoundaryOutUs)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

@OptIn(UnstableApi::class)
private class V3DynamicInsetShaderProgram(
    useHdr: Boolean,
    private val spec: V3DynamicInsetSpec,
    clipBoundaryOutUs: LongArray
) : BaseGlShaderProgram(useHdr, 1) {

    private val mainProgram: GlProgram
    private val copyProgram: GlProgram

    private var frameWidth: Int = 1280
    private var frameHeight: Int = 720

    private val histTex = IntArray(2)
    private val histFbo = IntArray(2)
    private var historyFboReady: Boolean = false
    private var hasPrevFrame: Boolean = false
    private var prevRawIdx: Int = 0
    private var dissolveSnapIdx: Int = 1
    private var dissolveStartUs: Long = -1L

    private val sortedBoundaries: LongArray = clipBoundaryOutUs
        .filter { it > 0L }
        .distinct()
        .sorted()
        .toLongArray()
    private var nextBoundaryIdx: Int = 0

    init {
        try {
            mainProgram = GlProgram(VERTEX_SHADER, MAIN_FRAGMENT_SHADER)
            mainProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
            copyProgram = GlProgram(VERTEX_SHADER, COPY_FRAGMENT_SHADER)
            copyProgram.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE
            )
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        val nextW = inputWidth.coerceAtLeast(1)
        val nextH = inputHeight.coerceAtLeast(1)
        val sizeChanged = nextW != frameWidth || nextH != frameHeight || !historyFboReady
        frameWidth = nextW
        frameHeight = nextH
        if (sizeChanged) {
            configureHistoryFbos(frameWidth, frameHeight)
        }
        return Size(frameWidth, frameHeight)
    }

    private fun configureHistoryFbos(width: Int, height: Int) {
        releaseHistoryFbos()
        val savedFbo = IntArray(1)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, savedFbo, 0)
        try {
            GLES20.glGenTextures(2, histTex, 0)
            GLES20.glGenFramebuffers(2, histFbo, 0)
            for (i in 0 until 2) {
                if (histTex[i] == 0 || histFbo[i] == 0) {
                    releaseHistoryFbos()
                    return
                }
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, histTex[i])
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexImage2D(
                    GLES20.GL_TEXTURE_2D,
                    0,
                    GLES20.GL_RGBA,
                    width,
                    height,
                    0,
                    GLES20.GL_RGBA,
                    GLES20.GL_UNSIGNED_BYTE,
                    null
                )
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, histFbo[i])
                GLES20.glFramebufferTexture2D(
                    GLES20.GL_FRAMEBUFFER,
                    GLES20.GL_COLOR_ATTACHMENT0,
                    GLES20.GL_TEXTURE_2D,
                    histTex[i],
                    0
                )
                if (GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) != GLES20.GL_FRAMEBUFFER_COMPLETE) {
                    releaseHistoryFbos()
                    return
                }
            }
            historyFboReady = true
            hasPrevFrame = false
        } catch (_: Throwable) {
            releaseHistoryFbos()
        } finally {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, savedFbo[0])
        }
    }

    private fun releaseHistoryFbos() {
        historyFboReady = false
        hasPrevFrame = false
        if (histFbo[0] != 0 || histFbo[1] != 0) {
            GLES20.glDeleteFramebuffers(2, histFbo, 0)
            histFbo.fill(0)
        }
        if (histTex[0] != 0 || histTex[1] != 0) {
            GLES20.glDeleteTextures(2, histTex, 0)
            histTex.fill(0)
        }
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        val callerFbo = IntArray(1)
        val callerViewport = IntArray(4)
        GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, callerFbo, 0)
        GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, callerViewport, 0)

        var justCrossedCut = false
        while (nextBoundaryIdx < sortedBoundaries.size && presentationTimeUs >= sortedBoundaries[nextBoundaryIdx]) {
            nextBoundaryIdx++
            justCrossedCut = true
        }
        if (justCrossedCut && historyFboReady && hasPrevFrame && spec.dissolveDurationUs > 0L) {
            dissolveSnapIdx = prevRawIdx
            prevRawIdx = 1 - prevRawIdx
            dissolveStartUs = presentationTimeUs
        }

        val dissolveWeight = if (historyFboReady && dissolveStartUs >= 0L) {
            spec.computeDissolveWeight(presentationTimeUs, dissolveStartUs)
        } else {
            0.0f
        }
        val temporalWeight = if (historyFboReady && hasPrevFrame && !justCrossedCut && dissolveWeight <= 0.001f) {
            spec.temporalBlendStrength.coerceIn(0.0f, 0.35f)
        } else {
            0.0f
        }
        val insetScale = spec.breathingInsetScale(presentationTimeUs)
        val timeSeed = ((presentationTimeUs / 1_000L) % 10_000L) * 0.001f

        try {
            mainProgram.use()
            mainProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            mainProgram.setSamplerTexIdUniform(
                "uPrevSampler",
                if (historyFboReady && hasPrevFrame) histTex[prevRawIdx] else inputTexId,
                1
            )
            mainProgram.setSamplerTexIdUniform(
                "uDissolveSampler",
                if (historyFboReady && dissolveWeight > 0.001f) histTex[dissolveSnapIdx] else inputTexId,
                2
            )
            mainProgram.setFloatsUniform("uResolution", floatArrayOf(frameWidth.toFloat(), frameHeight.toFloat()))
            mainProgram.setFloatsUniform("uLayout", floatArrayOf(insetScale, spec.cornerRadius, spec.borderWidth, spec.bgZoom))
            mainProgram.setFloatsUniform("uBgStyle", floatArrayOf(spec.blurRadiusPx, spec.bgBrightnessMul, spec.bgDarkOffset, spec.bgSaturation))
            mainProgram.setFloatsUniform("uFx", floatArrayOf(spec.vignetteStrength, spec.microGridStrength, spec.microGrainStrength, timeSeed))
            mainProgram.setFloatsUniform("uBlend", floatArrayOf(temporalWeight, dissolveWeight, spec.brightnessOffset, 0.0f))
            mainProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()

            if (historyFboReady) {
                GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE2)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)

                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, histFbo[prevRawIdx])
                GLES20.glViewport(0, 0, frameWidth, frameHeight)
                copyProgram.use()
                copyProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
                copyProgram.bindAttributesAndUniforms()
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
                GlUtil.checkGlError()
                hasPrevFrame = true
            }
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, callerFbo[0])
            GLES20.glViewport(callerViewport[0], callerViewport[1], callerViewport[2], callerViewport[3])
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        }
    }

    override fun release() {
        super.release()
        releaseHistoryFbos()
        try {
            mainProgram.delete()
            copyProgram.delete()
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

        private const val COPY_FRAGMENT_SHADER = """
precision mediump float;
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
void main() {
    gl_FragColor = texture2D(uTexSampler, vTexSamplingCoord);
}
"""

        private const val MAIN_FRAGMENT_SHADER = """
precision mediump float;
uniform sampler2D uTexSampler;
uniform sampler2D uPrevSampler;
uniform sampler2D uDissolveSampler;
uniform vec2 uResolution;
uniform vec4 uLayout;  // x=insetScale, y=cornerRadius, z=borderWidth, w=bgZoom
uniform vec4 uBgStyle; // x=blurPx, y=bgBrightnessMul, z=bgDarkOffset, w=bgSaturation
uniform vec4 uFx;      // x=vignetteStrength, y=microGridStrength, z=microGrainStrength, w=timeSeed
uniform vec4 uBlend;   // x=temporalWeight, y=dissolveWeight, z=brightnessOffset, w=unused
varying vec2 vTexSamplingCoord;

float sdRoundedBox(vec2 p, vec2 b, float r) {
    vec2 q = abs(p) - b + vec2(r);
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

vec2 clampUv(vec2 uv) {
    return clamp(uv, vec2(0.001), vec2(0.999));
}

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

vec3 sampleBlur21(vec2 uv, vec2 texel, float radiusPx) {
    vec2 r1 = texel * (radiusPx * 0.42);
    vec2 r2 = texel * (radiusPx * 0.85);
    vec2 r3 = texel * (radiusPx * 1.30);
    vec3 sum = texture2D(uTexSampler, clampUv(uv)).rgb * 0.14;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( r1.x,  r1.y) * 0.7071)).rgb * 0.085;
    sum += texture2D(uTexSampler, clampUv(uv + vec2(-r1.x,  r1.y) * 0.7071)).rgb * 0.085;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( r1.x, -r1.y) * 0.7071)).rgb * 0.085;
    sum += texture2D(uTexSampler, clampUv(uv + vec2(-r1.x, -r1.y) * 0.7071)).rgb * 0.085;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( 1.0000 * r2.x,  0.0000 * r2.y))).rgb * 0.045;
    sum += texture2D(uTexSampler, clampUv(uv + vec2(-1.0000 * r2.x,  0.0000 * r2.y))).rgb * 0.045;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( 0.0000 * r2.x,  1.0000 * r2.y))).rgb * 0.045;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( 0.0000 * r2.x, -1.0000 * r2.y))).rgb * 0.045;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( 0.7071 * r2.x,  0.7071 * r2.y))).rgb * 0.045;
    sum += texture2D(uTexSampler, clampUv(uv + vec2(-0.7071 * r2.x,  0.7071 * r2.y))).rgb * 0.045;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( 0.7071 * r2.x, -0.7071 * r2.y))).rgb * 0.045;
    sum += texture2D(uTexSampler, clampUv(uv + vec2(-0.7071 * r2.x, -0.7071 * r2.y))).rgb * 0.045;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( 0.9239 * r3.x,  0.3827 * r3.y))).rgb * 0.020;
    sum += texture2D(uTexSampler, clampUv(uv + vec2(-0.9239 * r3.x,  0.3827 * r3.y))).rgb * 0.020;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( 0.9239 * r3.x, -0.3827 * r3.y))).rgb * 0.020;
    sum += texture2D(uTexSampler, clampUv(uv + vec2(-0.9239 * r3.x, -0.3827 * r3.y))).rgb * 0.020;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( 0.3827 * r3.x,  0.9239 * r3.y))).rgb * 0.020;
    sum += texture2D(uTexSampler, clampUv(uv + vec2(-0.3827 * r3.x,  0.9239 * r3.y))).rgb * 0.020;
    sum += texture2D(uTexSampler, clampUv(uv + vec2( 0.3827 * r3.x, -0.9239 * r3.y))).rgb * 0.020;
    sum += texture2D(uTexSampler, clampUv(uv + vec2(-0.3827 * r3.x, -0.9239 * r3.y))).rgb * 0.020;
    return sum;
}

vec3 sampleBlur5Dissolve(vec2 uv, vec2 texel, float radiusPx) {
    vec2 r = texel * (radiusPx * 0.85);
    vec3 sum = texture2D(uDissolveSampler, clampUv(uv)).rgb * 0.28;
    sum += texture2D(uDissolveSampler, clampUv(uv + vec2( r.x,  r.y))).rgb * 0.18;
    sum += texture2D(uDissolveSampler, clampUv(uv + vec2(-r.x,  r.y))).rgb * 0.18;
    sum += texture2D(uDissolveSampler, clampUv(uv + vec2( r.x, -r.y))).rgb * 0.18;
    sum += texture2D(uDissolveSampler, clampUv(uv + vec2(-r.x, -r.y))).rgb * 0.18;
    return sum;
}

void main() {
    vec2 uv = vTexSamplingCoord;
    float minDim = max(1.0, min(uResolution.x, uResolution.y));
    vec2 aspect = uResolution / minDim;
    vec2 p = (uv - 0.5) * aspect;
    vec2 halfExtents = 0.5 * aspect;

    float insetScale = clamp(uLayout.x, 0.72, 0.96);
    float cornerRadius = uLayout.y;
    float borderWidth = uLayout.z;
    float bgZoom = max(1.0, uLayout.w);

    float blurPx = uBgStyle.x * (minDim / 720.0);
    float bgBrightMul = uBgStyle.y;
    float bgDarkOff = uBgStyle.z;
    float bgSat = uBgStyle.w;

    float vignetteStr = uFx.x;
    float microGridStr = uFx.y;
    float grainStr = uFx.z;
    float timeSeed = uFx.w;

    float temporalW = uBlend.x;
    float dissolveW = uBlend.y;
    float brightOff = uBlend.z;

    vec2 cardHalf = halfExtents * insetScale;
    float dCard = sdRoundedBox(p, cardHalf, cornerRadius);
    float aa = 1.5 / minDim;
    vec2 texel = 1.0 / max(uResolution, vec2(1.0));

    float insideCard = 1.0 - smoothstep(-aa, aa, dCard);
    vec3 color;

    if (insideCard > 0.001) {
        vec2 fgUv = clampUv((uv - 0.5) / insetScale + 0.5);
        vec3 fg = texture2D(uTexSampler, fgUv).rgb;

        if (temporalW > 0.001) {
            vec3 prevFg = texture2D(uPrevSampler, fgUv).rgb;
            float lCur = dot(fg, vec3(0.299, 0.587, 0.114));
            float lPrev = dot(prevFg, vec3(0.299, 0.587, 0.114));
            float cutGuard = 1.0 - smoothstep(0.14, 0.26, abs(lCur - lPrev));
            fg = mix(fg, prevFg, temporalW * cutGuard);
        }

        if (dissolveW > 0.001) {
            vec3 snapFg = texture2D(uDissolveSampler, fgUv).rgb;
            fg = mix(fg, snapFg, dissolveW);
        }

        fg = clamp(fg + vec3(brightOff), 0.0, 1.0);

        vec2 vc = (fgUv - 0.5) * 2.0;
        fg *= clamp(1.0 - dot(vc, vc) * vignetteStr, 0.55, 1.0);

        if (microGridStr > 0.001) {
            float gx = 1.0 - step(1.0, mod(gl_FragCoord.x, 28.0));
            float gy = 1.0 - step(1.0, mod(gl_FragCoord.y, 28.0));
            float gridMask = max(gx, gy);
            if (gridMask > 0.5) {
                float lum = dot(fg, vec3(0.299, 0.587, 0.114));
                fg = clamp(fg + vec3(microGridStr * (0.5 - lum)), 0.0, 1.0);
            }
        }

        if (grainStr > 0.001) {
            float n = hash12(gl_FragCoord.xy + vec2(timeSeed * 17.3, timeSeed * 31.7));
            fg = clamp(fg + (n - 0.5) * grainStr, 0.0, 1.0);
        }

        color = fg;
    } else {
        color = vec3(0.0);
    }

    if (insideCard < 0.999) {
        vec2 bgUv = clampUv((uv - 0.5) / bgZoom + 0.5);
        vec3 bgCol = sampleBlur21(bgUv, texel, blurPx);
        if (dissolveW > 0.001) {
            vec3 snapBg = sampleBlur5Dissolve(bgUv, texel, blurPx);
            bgCol = mix(bgCol, snapBg, dissolveW);
        }
        float bgLum = dot(bgCol, vec3(0.299, 0.587, 0.114));
        bgCol = mix(vec3(bgLum), bgCol, bgSat);
        bgCol = clamp(bgCol * bgBrightMul - vec3(bgDarkOff), 0.0, 1.0);

        if (grainStr > 0.001) {
            float bn = hash12(gl_FragCoord.xy + vec2(timeSeed * 13.1, timeSeed * 29.3));
            bgCol = clamp(bgCol + (bn - 0.5) * (grainStr * 0.65), 0.0, 1.0);
        }

        color = mix(bgCol, color, insideCard);
    }

    float outerBand = smoothstep(-aa, aa, dCard) * (1.0 - smoothstep(borderWidth - aa, borderWidth + aa, dCard));
    color = mix(color, vec3(0.86, 0.91, 0.98), outerBand * 0.36);

    float rimWidth = max(aa * 1.5, 1.5 / minDim);
    float rimMask = 1.0 - smoothstep(0.0, rimWidth, abs(dCard));
    color = mix(color, vec3(0.95, 0.98, 1.0), rimMask * 0.42);

    gl_FragColor = vec4(color, 1.0);
}
"""
    }
}
