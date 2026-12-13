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

@OptIn(UnstableApi::class)
class DelogoBlurGlEffect(
    boxes: List<DelogoBox>
) : GlEffect {
    private val normalizedBoxes: List<DelogoBox> = boxes.take(MAX_BOXES).map { it.clamped() }

    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return DelogoBlurShaderProgram(useHdr, normalizedBoxes)
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = normalizedBoxes.isEmpty()

    companion object {
        const val MAX_BOXES = 6
    }
}

@OptIn(UnstableApi::class)
private class DelogoBlurShaderProgram(
    useHdr: Boolean,
    private val boxes: List<DelogoBox>
) : BaseGlShaderProgram(useHdr, 1) {

    private val glProgram: GlProgram
    private var frameWidth: Int = 1280
    private var frameHeight: Int = 720

    private val rectFloats = FloatArray(DelogoBlurGlEffect.MAX_BOXES * 4)
    private val paramFloats = FloatArray(DelogoBlurGlEffect.MAX_BOXES * 4)

    init {
        for (i in 0 until DelogoBlurGlEffect.MAX_BOXES) {
            if (i < boxes.size) {
                val b = boxes[i]
                // UI coords have y=0 at top; GL texture UV has y=1 at top.
                val x0 = b.x
                val x1 = b.x + b.w
                val y0 = (1.0f - (b.y + b.h)).coerceIn(0f, 1f)
                val y1 = (1.0f - b.y).coerceIn(0f, 1f)
                rectFloats[i * 4 + 0] = x0
                rectFloats[i * 4 + 1] = y0
                rectFloats[i * 4 + 2] = x1
                rectFloats[i * 4 + 3] = y1

                paramFloats[i * 4 + 0] = b.mode.id.toFloat()
                paramFloats[i * 4 + 1] = b.strength
                paramFloats[i * 4 + 2] = b.feather
                paramFloats[i * 4 + 3] = 1.0f
            }
        }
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
        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setFloatsUniform("uResolution", floatArrayOf(frameWidth.toFloat(), frameHeight.toFloat()))
            glProgram.setIntUniform("uBoxCount", boxes.size)
            glProgram.setFloatsUniform("uBoxes", rectFloats)
            glProgram.setFloatsUniform("uParams", paramFloats)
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
uniform int uBoxCount;
uniform vec4 uBoxes[6];  // x0, y0, x1, y1 in GL UV
uniform vec4 uParams[6]; // x=mode(0=delogo,1=blur,2=mosaic), y=strength, z=feather, w=enabled
varying vec2 vTexSamplingCoord;

vec2 clampUv(vec2 uv) {
    return clamp(uv, vec2(0.001), vec2(0.999));
}

vec3 sampleEdgeAvg(vec2 uv, vec2 dir, vec2 texel) {
    vec3 c = texture2D(uTexSampler, clampUv(uv)).rgb * 0.4;
    c += texture2D(uTexSampler, clampUv(uv + dir * texel * 3.0)).rgb * 0.3;
    c += texture2D(uTexSampler, clampUv(uv - dir * texel * 3.0)).rgb * 0.3;
    return c;
}

vec3 computeTrueDelogo(vec2 uv, vec4 box, vec2 texel, float strength) {
    float bw = max(0.002, box.z - box.x);
    float bh = max(0.002, box.w - box.y);
    float lx = clamp((uv.x - box.x) / bw, 0.0, 1.0);
    float ly = clamp((uv.y - box.y) / bh, 0.0, 1.0);

    vec2 margin = texel * 2.5;
    vec3 leftCol   = sampleEdgeAvg(vec2(box.x - margin.x, uv.y), vec2(0.0, 1.0), texel);
    vec3 rightCol  = sampleEdgeAvg(vec2(box.z + margin.x, uv.y), vec2(0.0, 1.0), texel);
    vec3 bottomCol = sampleEdgeAvg(vec2(uv.x, box.y - margin.y), vec2(1.0, 0.0), texel);
    vec3 topCol    = sampleEdgeAvg(vec2(uv.x, box.w + margin.y), vec2(1.0, 0.0), texel);

    vec3 hBlend = mix(leftCol, rightCol, lx);
    vec3 vBlend = mix(bottomCol, topCol, ly);

    float wx = 1.0 / (min(lx, 1.0 - lx) + 0.025);
    float wy = 1.0 / (min(ly, 1.0 - ly) + 0.025);
    vec3 interp = (hBlend * wx + vBlend * wy) / (wx + wy);

    // Subtle multi-tap interior blur for soft texture continuity
    vec2 r = texel * (6.0 + 10.0 * strength);
    vec3 softOrig = texture2D(uTexSampler, clampUv(uv)).rgb * 0.20;
    softOrig += texture2D(uTexSampler, clampUv(uv + vec2(r.x, 0.0))).rgb * 0.20;
    softOrig += texture2D(uTexSampler, clampUv(uv - vec2(r.x, 0.0))).rgb * 0.20;
    softOrig += texture2D(uTexSampler, clampUv(uv + vec2(0.0, r.y))).rgb * 0.20;
    softOrig += texture2D(uTexSampler, clampUv(uv - vec2(0.0, r.y))).rgb * 0.20;

    return mix(softOrig, interp, clamp(strength * 0.96, 0.15, 0.98));
}

vec3 computeGaussianBlur(vec2 uv, vec2 texel, float strength) {
    float rad = 4.0 + strength * 18.0;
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
    return sum;
}

vec3 computeMosaic(vec2 uv, vec2 res, float strength) {
    float cellPx = 5.0 + strength * 26.0;
    vec2 cell = vec2(cellPx) / max(res, vec2(1.0));
    vec2 snapped = (floor(uv / cell) + 0.5) * cell;
    return texture2D(uTexSampler, clampUv(snapped)).rgb;
}

void main() {
    vec2 uv = vTexSamplingCoord;
    vec3 col = texture2D(uTexSampler, clampUv(uv)).rgb;
    vec2 texel = 1.0 / max(uResolution, vec2(1.0));

    for (int i = 0; i < 6; i++) {
        if (i >= uBoxCount) break;
        vec4 box = uBoxes[i];
        vec4 prm = uParams[i];
        if (prm.w < 0.5) continue;

        if (uv.x >= box.x && uv.x <= box.z && uv.y >= box.y && uv.y <= box.w) {
            float mode = prm.x;
            float strength = prm.y;
            float feather = prm.z;

            vec3 effectCol;
            if (mode < 0.5) {
                effectCol = computeTrueDelogo(uv, box, texel, strength);
            } else if (mode < 1.5) {
                effectCol = computeGaussianBlur(uv, texel, strength);
            } else {
                effectCol = computeMosaic(uv, uResolution, strength);
            }

            float bw = max(0.002, box.z - box.x);
            float bh = max(0.002, box.w - box.y);
            float nx = min((uv.x - box.x) / bw, (box.z - uv.x) / bw);
            float ny = min((uv.y - box.y) / bh, (box.w - uv.y) / bh);
            float edgeDist = min(nx, ny);
            float mask = (feather > 0.005) ? smoothstep(0.0, feather * 0.5, edgeDist) : 1.0;

            col = mix(col, effectCol, mask);
        }
    }

    gl_FragColor = vec4(col, 1.0);
}
"""
    }
}
