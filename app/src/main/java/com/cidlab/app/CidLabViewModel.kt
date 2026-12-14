package com.cidlab.app

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.cidlab.app.engine.DelogoBox
import com.cidlab.app.engine.LabConfig
import com.cidlab.app.engine.PatternVideoRenderer
import com.cidlab.app.engine.PresetRepository
import com.cidlab.app.engine.RenderPatternOutput
import com.cidlab.app.engine.SavedPreset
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

enum class LabTab(val label: String) {
    DELOGO("Delogo"),
    CROP_RATIO("Crop & Ratio"),
    TIMELINE("Timeline"),
    VISUAL("Visual"),
    PRESETS("Presets")
}

data class CidLabUiState(
    val videoMeta: SourceVideoMeta? = null,
    val previewBitmap: Bitmap? = null,
    val previewTimeMs: Long = 0L,
    val startOffsetMs: Long = 0L,
    val testWindow: TestWindowOption = TestWindowOption.SEC_60,
    val activeTab: LabTab = LabTab.DELOGO,
    val config: LabConfig = LabConfig(),
    val activeDelogoId: String? = null,
    val presets: List<SavedPreset> = emptyList(),
    val batchPresetIds: Set<String> = emptySet(),
    val activePresetName: String? = null,
    val isRendering: Boolean = false,
    val renderProgress: Int = 0,
    val renderStatusText: String = "",
    val batchIndex: Int = 0,
    val batchTotal: Int = 0,
    val errorText: String? = null,
    val outputs: List<RenderPatternOutput> = emptyList()
)

class CidLabViewModel(application: Application) : AndroidViewModel(application) {
    private val _state = MutableStateFlow(
        CidLabUiState(presets = PresetRepository.loadAll(application))
    )
    val state: StateFlow<CidLabUiState> = _state.asStateFlow()

    private var renderJob: Job? = null
    private var previewJob: Job? = null

    fun onVideoPicked(uri: Uri) {
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            _state.update { it.copy(errorText = null, renderStatusText = "Video စစ်ဆေးနေသည်...") }
            val displayName = resolveDisplayName(uri) ?: "video.mp4"
            runCatching {
                PatternVideoRenderer.probeVideo(ctx, uri, displayName)
            }.onSuccess { meta ->
                val initialSeek = (meta.durationMs / 4L).coerceAtMost(5_000L)
                _state.update {
                    it.copy(
                        videoMeta = meta,
                        previewTimeMs = initialSeek,
                        startOffsetMs = 0L,
                        renderStatusText = "",
                        errorText = if (meta.durationMs <= 0L) "Video duration ဖတ်မရပါ" else null
                    )
                }
                if (meta.durationMs > 0L) {
                    loadPreviewAt(uri, initialSeek)
                }
            }.onFailure { err ->
                _state.update { it.copy(errorText = "Video ဖတ်မရပါ: ${err.message}", renderStatusText = "") }
            }
        }
    }

    fun seekPreview(timeMs: Long) {
        val meta = _state.value.videoMeta ?: return
        val clamped = timeMs.coerceIn(0L, meta.durationMs.coerceAtLeast(0L))
        _state.update { it.copy(previewTimeMs = clamped) }
        loadPreviewAt(meta.uri, clamped)
    }

    private fun loadPreviewAt(uri: Uri, timeMs: Long) {
        previewJob?.cancel()
        val ctx = getApplication<Application>()
        previewJob = viewModelScope.launch {
            val bmp = PatternVideoRenderer.extractPreviewFrame(ctx, uri, timeMs)
            if (bmp != null) {
                _state.update { it.copy(previewBitmap = bmp) }
            }
        }
    }

    fun setTestWindow(option: TestWindowOption) {
        _state.update { it.copy(testWindow = option) }
    }

    fun setStartOffsetMs(offsetMs: Long) {
        val dur = _state.value.videoMeta?.durationMs ?: Long.MAX_VALUE
        val safe = offsetMs.coerceIn(0L, (dur - 1_000L).coerceAtLeast(0L))
        _state.update { it.copy(startOffsetMs = safe) }
    }

    fun setActiveTab(tab: LabTab) {
        _state.update { it.copy(activeTab = tab) }
    }

    fun updateConfig(transform: (LabConfig) -> LabConfig) {
        _state.update { cur ->
            val updated = transform(cur.config)
            val validActiveId = if (updated.delogoBoxes.any { it.id == cur.activeDelogoId }) {
                cur.activeDelogoId
            } else {
                updated.delogoBoxes.firstOrNull()?.id
            }
            cur.copy(config = updated, activeDelogoId = validActiveId)
        }
    }

    fun selectDelogoBox(id: String) {
        _state.update { it.copy(activeDelogoId = id) }
    }

    fun addDelogoBox(template: DelogoBox = DelogoBox()) {
        _state.update { cur ->
            if (cur.config.delogoBoxes.size >= 6) {
                return@update cur.copy(errorText = "Delogo box အများဆုံး 6 ခုအထိ ထည့်နိုင်ပါတယ်")
            }
            val box = template.clamped()
            cur.copy(
                config = cur.config.copy(delogoBoxes = cur.config.delogoBoxes + box),
                activeDelogoId = box.id,
                errorText = null
            )
        }
    }

    fun updateDelogoBox(id: String, transform: (DelogoBox) -> DelogoBox) {
        _state.update { cur ->
            val nextBoxes = cur.config.delogoBoxes.map { b ->
                if (b.id == id) transform(b).clamped() else b
            }
            cur.copy(config = cur.config.copy(delogoBoxes = nextBoxes))
        }
    }

    fun removeDelogoBox(id: String) {
        _state.update { cur ->
            val nextBoxes = cur.config.delogoBoxes.filterNot { it.id == id }
            val nextActive = if (cur.activeDelogoId == id) nextBoxes.firstOrNull()?.id else cur.activeDelogoId
            cur.copy(config = cur.config.copy(delogoBoxes = nextBoxes), activeDelogoId = nextActive)
        }
    }

    fun savePreset(name: String) {
        val ctx = getApplication<Application>()
        val saved = PresetRepository.saveUserPreset(ctx, name, _state.value.config)
        _state.update {
            it.copy(
                presets = PresetRepository.loadAll(ctx),
                activePresetName = saved.name,
                renderStatusText = "Preset '${saved.name}' သိမ်းပြီးပါပြီ"
            )
        }
    }

    fun loadPreset(preset: SavedPreset) {
        _state.update {
            it.copy(
                config = preset.config,
                activeDelogoId = preset.config.delogoBoxes.firstOrNull()?.id,
                activePresetName = preset.name,
                renderStatusText = "Preset '${preset.name}' တင်ပြီးပါပြီ"
            )
        }
    }

    fun deletePreset(preset: SavedPreset) {
        if (preset.isBuiltIn) return
        val ctx = getApplication<Application>()
        PresetRepository.deleteUserPreset(ctx, preset.id)
        _state.update {
            it.copy(
                presets = PresetRepository.loadAll(ctx),
                batchPresetIds = it.batchPresetIds - preset.id
            )
        }
    }

    fun toggleBatchPreset(id: String) {
        _state.update { cur ->
            val next = if (id in cur.batchPresetIds) cur.batchPresetIds - id else cur.batchPresetIds + id
            cur.copy(batchPresetIds = next)
        }
    }

    fun renderCurrentConfig() {
        val cur = _state.value
        val meta = cur.videoMeta ?: run {
            _state.update { it.copy(errorText = "အရင်ဆုံး ဗီဒီယိုတစ်ပုဒ် ရွေးပေးပါ") }
            return
        }
        val label = cur.activePresetName ?: "MANUAL"
        runJobBatch(meta, listOf(label to cur.config), cur.testWindow.maxMs, cur.startOffsetMs)
    }

    fun renderSelectedBatchPresets() {
        val cur = _state.value
        val meta = cur.videoMeta ?: run {
            _state.update { it.copy(errorText = "အရင်ဆုံး ဗီဒီယိုတစ်ပုဒ် ရွေးပေးပါ") }
            return
        }
        val chosen = cur.presets.filter { it.id in cur.batchPresetIds }.map { it.name to it.config }
        if (chosen.isEmpty()) {
            _state.update { it.copy(errorText = "Batch ထုတ်ဖို့ Preset အနည်းဆုံး ၁ ခု ရွေးပေးပါ") }
            return
        }
        runJobBatch(meta, chosen, cur.testWindow.maxMs, cur.startOffsetMs)
    }

    fun cancelRender() {
        renderJob?.cancel()
        renderJob = null
        _state.update {
            it.copy(isRendering = false, renderProgress = 0, renderStatusText = "ရပ်လိုက်ပါပြီ")
        }
    }

    private fun runJobBatch(
        meta: SourceVideoMeta,
        items: List<Pair<String, LabConfig>>,
        maxWindowMs: Long,
        startOffsetMs: Long
    ) {
        if (renderJob?.isActive == true) return
        val ctx = getApplication<Application>()
        renderJob = viewModelScope.launch {
            _state.update {
                it.copy(
                    isRendering = true,
                    errorText = null,
                    batchIndex = 0,
                    batchTotal = items.size,
                    renderProgress = 0,
                    renderStatusText = "စတင်နေသည်..."
                )
            }
            try {
                items.forEachIndexed { idx, (label, cfg) ->
                    _state.update {
                        it.copy(
                            batchIndex = idx + 1,
                            renderProgress = 0,
                            renderStatusText = "[${idx + 1}/${items.size}] $label စတင်နေသည်..."
                        )
                    }
                    val result = PatternVideoRenderer.renderConfig(
                        context = ctx,
                        meta = meta,
                        config = cfg,
                        label = label,
                        maxSourceWindowMs = maxWindowMs,
                        startOffsetMs = startOffsetMs,
                        onStatus = { msg, pct ->
                            _state.update {
                                it.copy(
                                    renderProgress = pct,
                                    renderStatusText = "[${idx + 1}/${items.size}] $msg"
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
                        renderStatusText = "အားလုံးပြီးပါပြီ (${items.size} ခု) — Movies/CIDLab ထဲ သိမ်းပြီး"
                    )
                }
            } catch (_: CancellationException) {
                _state.update { it.copy(isRendering = false, renderStatusText = "ရပ်လိုက်ပါပြီ") }
            } catch (err: Throwable) {
                val chain = generateSequence<Throwable>(err) { it.cause }
                    .map { t ->
                        val cls = t.javaClass.simpleName
                        val msg = t.message?.takeIf { it.isNotBlank() }
                        if (msg != null) "$cls: $msg" else cls
                    }
                    .distinct()
                    .joinToString(" -> ")
                _state.update {
                    it.copy(
                        isRendering = false,
                        errorText = "Render error: $chain",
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
