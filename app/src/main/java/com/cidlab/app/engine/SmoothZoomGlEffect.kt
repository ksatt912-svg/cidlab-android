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
class SmoothZoomGlEffect(
    private val zoomStart: Float = 1.0f,
    private val zoomEnd: Float = 1.12f,
    private val durationUs: Long = 1_000_000L,
    private val anchorX: Float = 0.5f,
    private val tiltDeg: Float = 0.0f,
    private val anchorY: Float = 0.5f,
    private val panDriftX: Float = 0.0f,
    private val squeezeX: Float = 1.0f
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram {
        return SmoothZoomShaderProgram(
            useHdr = useHdr,
            zoomStart = zoomStart.coerceIn(1.0f, 1.55f),
            zoomEnd = zoomEnd.coerceIn(1.0f, 1.55f),
            durationUs = durationUs.coerceAtLeast(100_000L),
            anchorX = anchorX.coerceIn(0.20f, 0.80f),
            tiltDeg = tiltDeg.coerceIn(-6.0f, 6.0f),
            anchorY = anchorY.coerceIn(0.20f, 0.80f),
            panDriftX = panDriftX.coerceIn(-0.06f, 0.06f),
            squeezeX = squeezeX.coerceIn(0.90f, 1.10f)
        )
    }

    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean =
        abs(zoomEnd - zoomStart) < 0.002f &&
            abs(zoomStart - 1.0f) < 0.002f &&
            abs(tiltDeg) < 0.02f &&
            abs(anchorX - 0.5f) < 0.005f &&
            abs(anchorY - 0.5f) < 0.005f &&
            abs(panDriftX) < 0.001f &&
            abs(squeezeX - 1.0f) < 0.002f
}

@OptIn(UnstableApi::class)
private class SmoothZoomShaderProgram(
    useHdr: Boolean,
    private val zoomStart: Float,
    private val zoomEnd: Float,
    private val durationUs: Long,
    private val anchorX: Float,
    private val tiltDeg: Float,
    private val anchorY: Float,
    private val panDriftX: Float,
    private val squeezeX: Float
) : BaseGlShaderProgram(useHdr, 1) {

    private val glProgram: GlProgram
    private var firstPtsUs: Long = Long.MIN_VALUE
    private var frameWidth: Int = 1280
    private var frameHeight: Int = 720
    private val tiltRad: Float = Math.toRadians(tiltDeg.toDouble()).toFloat()
    private val safetyScale: Float = maxOf(
        if (abs(tiltDeg) > 0.05f) 1.0f + abs(kotlin.math.sin(tiltRad.toDouble()).toFloat()) * 1.65f else 1.0f,
        if (squeezeX < 1.0f) (1.0f / squeezeX) else 1.0f,
        if (squeezeX > 1.0f) squeezeX else 1.0f
    )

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
        if (firstPtsUs == Long.MIN_VALUE) {
            firstPtsUs = presentationTimeUs
        }
        val elapsed = (presentationTimeUs - firstPtsUs).coerceAtLeast(0L)
        val t = (elapsed.toFloat() / durationUs.toFloat()).coerceIn(0f, 1f)
        val eased = t * t * (3f - 2f * t)
        val currentZoom = (zoomStart + (zoomEnd - zoomStart) * eased) * safetyScale
        val currentPanOffsetX = panDriftX * (t - 0.5f)
        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setFloatsUniform("uResolution", floatArrayOf(frameWidth.toFloat(), frameHeight.toFloat()))
            glProgram.setFloatsUniform("uCamera", floatArrayOf(currentZoom, anchorX, tiltRad, anchorY))
            glProgram.setFloatsUniform("uExtra", floatArrayOf(currentPanOffsetX, squeezeX, 0.0f, 0.0f))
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
uniform vec4 uCamera;
uniform vec4 uExtra;
varying vec2 vTexSamplingCoord;

void main() {
    float z = max(1.0, uCamera.x);
    float anchorX = uCamera.y;
    float ang = uCamera.z;
    float anchorY = uCamera.w;
    float panOffsetX = uExtra.x;
    float squeezeX = clamp(uExtra.y, 0.85, 1.15);

    float minDim = max(1.0, min(uResolution.x, uResolution.y));
    vec2 aspect = uResolution / minDim;
    vec2 p = (vTexSamplingCoord - 0.5) * aspect;

    float c = cos(ang);
    float s = sin(ang);
    vec2 rp = vec2(p.x * c - p.y * s, p.x * s + p.y * c);
    vec2 centered = rp / aspect;
    centered.x /= squeezeX;

    float maxShiftX = max(0.0, 1.0 - 1.0 / max(1.0, z * squeezeX)) * 0.45;
    float maxShiftY = max(0.0, 1.0 - 1.0 / max(1.0, z)) * 0.45;
    float panX = clamp((anchorX - 0.5) * 2.0 * maxShiftX + panOffsetX, -maxShiftX, maxShiftX);
    float panY = (0.5 - anchorY) * 2.0 * maxShiftY;
    vec2 uv = clamp(centered / z + vec2(0.5 + panX, 0.5 + panY), vec2(0.001), vec2(0.999));
    gl_FragColor = texture2D(uTexSampler, uv);
}
"""
    }
}
