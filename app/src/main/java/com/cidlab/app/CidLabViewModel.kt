package com.cidlab.app

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cidlab.app.engine.CidPattern
import com.cidlab.app.engine.CidPatternCatalog
import com.cidlab.app.engine.PatternVideoRenderer
import com.cidlab.app.engine.RenderPatternOutput
import com.cidlab.app.engine.SourceVideoMeta
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class TestWindowOption(val label: String, val maxMs: Long) {
    SEC_30("30s", 30_000L),
    SEC_60("60s", 60_000L),
    MIN_2("2 min", 120_000L),
    FULL("Full", Long.MAX_VALUE)
}

data class CustomPatternDraft(
    val playSec: Float = 2.9f,
    val freezeSec: Float = 1.0f,
    val skipSec: Float = 1.0f,
    val speed: Float = 1.0f,
    val freezeZoomEnd: Float = 1.12f,
    val mirror: Boolean = false,
    val dynamicCamera: Boolean = false,
    val colorAndCrop: Boolean = false
) {
    fun toPattern(): CidPattern = CidPattern(
        id = "custom",
        code = "CUST",
        title = "Custom: ${"%.1f".format(playSec)}s Play → ${"%.1f".format(freezeSec)}s Freeze → ${"%.1f".format(skipSec)}s Skip",
        subtitle = "ကိုယ်တိုင်ချိန်ထားသော Pattern",
        playSourceMs = (playSec * 1000f).toLong().coerceIn(500L, 5000L),
        freezeMs = (freezeSec * 1000f).toLong().coerceIn(0L, 3000L),
        skipMs = (skipSec * 1000f).toLong().coerceIn(0L, 5000L),
        speed = speed.coerceIn(0.70f, 1.30f),
        freezeZoomStart = 1.0f,
        freezeZoomEnd = freezeZoomEnd.coerceIn(1.0f, 1.30f),
        mirrorHorizontal = mirror,
        dynamicCamera = dynamicCamera,
        colorAndCrop = colorAndCrop
    )
}

data class CidLabUiState(
    val videoMeta: SourceVideoMeta? = null,
    val testWindow: TestWindowOption = TestWindowOption.SEC_60,
    val selectedPatternIds: Set<String> = setOf(CidPatternCatalog.presets.first().id),
    val customDraft: CustomPatternDraft = CustomPatternDraft(),
    val isRendering: Boolean = false,
    val renderProgress: Int = 0,
    val renderStatusText: String = "",
    val batchIndex: Int = 0,
    val batchTotal: Int = 0,
    val errorText: String? = null,
    val outputs: List<RenderPatternOutput> = emptyList()
)

class CidLabViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(CidLabUiState())
    val state: StateFlow<CidLabUiState> = _state.asStateFlow()

    private var renderJob: Job? = null

    fun onVideoPicked(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _state.update { it.copy(errorText = null, renderStatusText = "Video စစ်ဆေးနေသည်...") }
            val displayName = resolveDisplayName(uri) ?: "video.mp4"
            runCatching {
                PatternVideoRenderer.probeVideo(ctx, uri, displayName)
            }.onSuccess { meta ->
                _state.update {
                    it.copy(
                        videoMeta = meta,
                        renderStatusText = "",
                        errorText = if (meta.durationMs <= 0L) "Video duration ဖတ်မရပါ" else null
                    )
                }
            }.onFailure { err ->
                _state.update { it.copy(errorText = "Video ဖတ်မရပါ: ${err.message}", renderStatusText = "") }
            }
        }
    }

    fun setTestWindow(option: TestWindowOption) {
        _state.update { it.copy(testWindow = option) }
    }

    fun togglePattern(id: String) {
        _state.update { cur ->
            val next = if (id in cur.selectedPatternIds) {
                cur.selectedPatternIds - id
            } else {
                cur.selectedPatternIds + id
            }
            cur.copy(selectedPatternIds = next)
        }
    }

    fun selectPresetGroup(ids: Set<String>) {
        _state.update { it.copy(selectedPatternIds = ids) }
    }

    fun updateCustomDraft(transform: (CustomPatternDraft) -> CustomPatternDraft) {
        _state.update { it.copy(customDraft = transform(it.customDraft)) }
    }

    fun startBatchRender() {
        val current = _state.value
        val meta = current.videoMeta ?: run {
            _state.update { it.copy(errorText = "အရင်ဆုံး ဗီဒီယိုတစ်ပုဒ် ရွေးပေးပါ") }
            return
        }
        val patterns = CidPatternCatalog.presets.filter { it.id in current.selectedPatternIds }
        if (patterns.isEmpty()) {
            _state.update { it.copy(errorText = "အနည်းဆုံး Pattern တစ်ခု ရွေးပေးပါ") }
            return
        }
        runPatterns(meta, patterns, current.testWindow.maxMs)
    }

    fun startCustomRender() {
        val current = _state.value
        val meta = current.videoMeta ?: run {
            _state.update { it.copy(errorText = "အရင်ဆုံး ဗီဒီယိုတစ်ပုဒ် ရွေးပေးပါ") }
            return
        }
        runPatterns(meta, listOf(current.customDraft.toPattern()), current.testWindow.maxMs)
    }

    fun cancelRender() {
        renderJob?.cancel()
        renderJob = null
        _state.update {
            it.copy(
                isRendering = false,
                renderProgress = 0,
                renderStatusText = "ရပ်လိုက်ပါပြီ"
            )
        }
    }

    private fun runPatterns(meta: SourceVideoMeta, patterns: List<CidPattern>, maxWindowMs: Long) {
        if (renderJob?.isActive == true) return
        val ctx = getApplication<Application>()
        renderJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isRendering = true,
                    errorText = null,
                    batchIndex = 0,
                    batchTotal = patterns.size,
                    renderProgress = 0,
                    renderStatusText = "စတင်နေသည်..."
                )
            }
            try {
                patterns.forEachIndexed { idx, pattern ->
                    _state.update {
                        it.copy(
                            batchIndex = idx + 1,
                            renderProgress = 0,
                            renderStatusText = "[${idx + 1}/${patterns.size}] ${pattern.code} စတင်နေသည်..."
                        )
                    }
                    val result = PatternVideoRenderer.renderPattern(
                        context = ctx,
                        meta = meta,
                        pattern = pattern,
                        maxSourceWindowMs = maxWindowMs,
                        onStatus = { msg, pct ->
                            _state.update {
                                it.copy(
                                    renderProgress = pct,
                                    renderStatusText = "[${idx + 1}/${patterns.size}] $msg"
                                )
                            }
                        }
                    )
                    _state.update { cur ->
                        cur.copy(outputs = listOf(result) + cur.outputs)
                    }
                }
                _state.update {
                    it.copy(
                        isRendering = false,
                        renderProgress = 100,
                        renderStatusText = "အားလုံးပြီးပါပြီ (${patterns.size} ခု) — Movies/CIDLab ထဲ သိမ်းပြီး"
                    )
                }
            } catch (_: CancellationException) {
                _state.update { it.copy(isRendering = false, renderStatusText = "ရပ်လိုက်ပါပြီ") }
            } catch (err: Throwable) {
                _state.update {
                    it.copy(
                        isRendering = false,
                        errorText = "Render error: ${err.message ?: err.javaClass.simpleName}",
                        renderStatusText = ""
                    )
                }
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        val ctx = getApplication<Application>()
        return runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }
}
