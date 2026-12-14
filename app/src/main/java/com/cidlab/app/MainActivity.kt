package com.cidlab.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.cidlab.app.engine.AspectRatioOption
import com.cidlab.app.engine.CropMargins
import com.cidlab.app.engine.DelogoBox
import com.cidlab.app.engine.DelogoMode
import com.cidlab.app.engine.FreezeDirection
import com.cidlab.app.engine.LabConfig
import com.cidlab.app.engine.PatternVideoRenderer
import com.cidlab.app.engine.RatioFitMode
import com.cidlab.app.engine.RenderPatternOutput
import com.cidlab.app.engine.SavedPreset
import kotlin.math.roundToInt

private val BgDark = Color(0xFF0D1117)
private val CardDark = Color(0xFF161B22)
private val BorderDark = Color(0xFF2B323C)
private val AccentAmber = Color(0xFFF59E0B)
private val AccentGreen = Color(0xFF22C55E)
private val TextPrimary = Color(0xFFF0F6FC)
private val TextSecondary = Color(0xFF8B949E)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = AccentAmber,
                    onPrimary = Color(0xFF111111),
                    background = BgDark,
                    surface = CardDark,
                    onBackground = TextPrimary,
                    onSurface = TextPrimary
                )
            ) {
                CidLabScreen()
            }
        }
    }
}

@Composable
fun CidLabScreen(vm: CidLabViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) vm.onVideoPicked(uri)
    }

    Scaffold(
        containerColor = BgDark,
        bottomBar = {
            BottomActionBar(
                state = state,
                onExportManual = { vm.renderCurrentConfig() },
                onExportBatch = { vm.renderSelectedBatchPresets() },
                onCancel = { vm.cancelRender() }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("CID Test Lab v2", color = TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text("Manual Anti-CID • Delogo • Crop & Preset Lab", color = TextSecondary, fontSize = 12.sp)
                    }
                    Button(
                        onClick = { videoPicker.launch("video/*") },
                        enabled = !state.isRendering,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Movie, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.videoMeta == null) "Video ရွေး" else "ပြောင်း", fontSize = 12.sp)
                    }
                }
            }

            // Interactive Video Preview + Seekbar + Test Window
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, BorderDark),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val meta = state.videoMeta
                        if (meta != null) {
                            InteractiveVideoPreview(
                                bitmap = state.previewBitmap,
                                videoWidth = meta.width,
                                videoHeight = meta.height,
                                delogoBoxes = state.config.delogoBoxes,
                                activeDelogoId = state.activeDelogoId,
                                cropMargins = state.config.cropMargins,
                                cropInteractive = state.activeTab == LabTab.CROP_RATIO,
                                mirrorHorizontal = state.config.mirrorHorizontal,
                                onSelectDelogo = { vm.selectDelogoBox(it) },
                                onUpdateDelogo = { id, fn -> vm.updateDelogoBox(id, fn) },
                                onUpdateCrop = { fn -> vm.updateConfig { it.copy(cropMargins = fn(it.cropMargins)) } }
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Preview @ ${formatMs(state.previewTimeMs)} / ${formatMs(meta.durationMs)}",
                                    color = TextSecondary,
                                    fontSize = 11.sp
                                )
                                val (outW, outH) = PatternVideoRenderer.computeTargetDimensions(meta, state.config)
                                Text(
                                    text = "Out: ${outW}x${outH}",
                                    color = AccentAmber,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Slider(
                                value = state.previewTimeMs.toFloat(),
                                onValueChange = { vm.seekPreview(it.toLong()) },
                                valueRange = 0f..meta.durationMs.coerceAtLeast(100L).toFloat(),
                                enabled = !state.isRendering
                            )
                        } else {
                            Text(
                                text = "အပေါ်က 'Video ရွေး' ခလုတ်နှိပ်ပြီး စမ်းမယ့်ဗီဒီယို ထည့်ပါ (Preview ပေါ်မှာ Delogo နဲ့ Crop လက်နဲ့ဆွဲချိန်နိုင်ပါတယ်)။",
                                color = TextSecondary,
                                fontSize = 12.sp
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Test:", color = TextSecondary, fontSize = 11.sp)
                            TestWindowOption.entries.forEach { opt ->
                                FilterChip(
                                    selected = state.testWindow == opt,
                                    onClick = { vm.setTestWindow(opt) },
                                    enabled = !state.isRendering,
                                    label = { Text(opt.label, fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AccentAmber,
                                        selectedLabelColor = Color.Black
                                    )
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Start (${formatMs(state.startOffsetMs)}):", color = TextSecondary, fontSize = 11.sp)
                            listOf(0L to "0:00", 30_000L to "0:30", 60_000L to "1:00").forEach { (ms, lbl) ->
                                FilterChip(
                                    selected = state.startOffsetMs == ms,
                                    onClick = { vm.setStartOffsetMs(ms) },
                                    enabled = !state.isRendering,
                                    label = { Text(lbl, fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AccentAmber,
                                        selectedLabelColor = Color.Black
                                    )
                                )
                            }
                            if (state.videoMeta != null) {
                                FilterChip(
                                    selected = state.startOffsetMs == state.previewTimeMs && state.startOffsetMs !in listOf(0L, 30_000L, 60_000L),
                                    onClick = { vm.setStartOffsetMs(state.previewTimeMs) },
                                    enabled = !state.isRendering,
                                    label = { Text("Preview မှ", fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = AccentAmber,
                                        selectedLabelColor = Color.Black
                                    )
                                )
                            }
                        }
                    }
                }
            }

            if (!state.errorText.isNullOrBlank()) {
                item {
                    Surface(
                        color = Color(0xFF3A1619),
                        border = BorderStroke(1.dp, Color(0xFFEF4444)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = state.errorText.orEmpty(),
                            color = Color(0xFFFCA5A5),
                            fontSize = 12.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }

            // Completed Exports
            if (state.outputs.isNotEmpty()) {
                item {
                    Text(
                        text = "ထုတ်ပြီးသား (${state.outputs.size}) — Movies/CIDLab",
                        color = AccentGreen,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
                items(state.outputs, key = { "${it.label}_${it.savedRelativePath}" }) { out ->
                    ExportResultCard(
                        output = out,
                        onPlay = {
                            val intent = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(out.galleryUri, "video/mp4")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { context.startActivity(intent) }
                        },
                        onShare = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "video/mp4"
                                putExtra(Intent.EXTRA_STREAM, out.galleryUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { context.startActivity(Intent.createChooser(intent, "Share ${out.label}")) }
                        }
                    )
                }
            }

            // Tab Strip
            item {
                ScrollableTabRow(
                    selectedTabIndex = state.activeTab.ordinal,
                    containerColor = CardDark,
                    contentColor = AccentAmber,
                    edgePadding = 4.dp
                ) {
                    LabTab.entries.forEach { tab ->
                        Tab(
                            selected = state.activeTab == tab,
                            onClick = { vm.setActiveTab(tab) },
                            text = {
                                Text(
                                    text = if (tab == LabTab.DELOGO && state.config.delogoBoxes.isNotEmpty()) {
                                        "${tab.label} (${state.config.delogoBoxes.size})"
                                    } else {
                                        tab.label
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = if (state.activeTab == tab) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        )
                    }
                }
            }

            // Active Tab Content
            item {
                when (state.activeTab) {
                    LabTab.DELOGO -> DelogoTabSection(
                        boxes = state.config.delogoBoxes,
                        activeId = state.activeDelogoId,
                        enabled = !state.isRendering,
                        onAdd = { vm.addDelogoBox(it) },
                        onSelect = { vm.selectDelogoBox(it) },
                        onUpdate = { id, fn -> vm.updateDelogoBox(id, fn) },
                        onRemove = { vm.removeDelogoBox(it) }
                    )
                    LabTab.CROP_RATIO -> CropRatioTabSection(
                        config = state.config,
                        enabled = !state.isRendering,
                        onUpdate = { vm.updateConfig(it) }
                    )
                    LabTab.TIMELINE -> TimelineTabSection(
                        config = state.config,
                        enabled = !state.isRendering,
                        onUpdate = { vm.updateConfig(it) }
                    )
                    LabTab.VISUAL -> VisualTabSection(
                        config = state.config,
                        enabled = !state.isRendering,
                        onUpdate = { vm.updateConfig(it) }
                    )
                    LabTab.PRESETS -> PresetsTabSection(
                        presets = state.presets,
                        batchIds = state.batchPresetIds,
                        enabled = !state.isRendering,
                        onSave = { vm.savePreset(it) },
                        onLoad = { vm.loadPreset(it) },
                        onDelete = { vm.deletePreset(it) },
                        onToggleBatch = { vm.toggleBatchPreset(it) }
                    )
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DelogoTabSection(
    boxes: List<DelogoBox>,
    activeId: String?,
    enabled: Boolean,
    onAdd: (DelogoBox) -> Unit,
    onSelect: (String) -> Unit,
    onUpdate: (String, (DelogoBox) -> DelogoBox) -> Unit,
    onRemove: (String) -> Unit
) {
    SectionCard("Delogo Blur (Logo / Watermark / စာတန်း ဖျောက်ရန်)") {
        Text(
            text = "Preview ပုံပေါ်မှာ လက်နဲ့ ဆွဲရွှေ့ / အဝိုင်းလေးကနေ ချဲ့ချုံ့နိုင်သလို အောက်က slider နဲ့လည်း ချိန်လို့ရပါတယ်။",
            color = TextSecondary,
            fontSize = 11.sp
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SmallActionButton("+ Box ထည့်", enabled) {
                onAdd(DelogoBox(x = 0.06f, y = 0.06f, w = 0.26f, h = 0.12f))
            }
            SmallActionButton("+ Top-Right", enabled) {
                onAdd(DelogoBox(x = 0.70f, y = 0.05f, w = 0.25f, h = 0.12f))
            }
            SmallActionButton("+ Bottom-Sub", enabled) {
                onAdd(DelogoBox(x = 0.10f, y = 0.78f, w = 0.80f, h = 0.14f, mode = DelogoMode.GAUSSIAN_BLUR))
            }
            SmallActionButton("+ Bottom-Right", enabled) {
                onAdd(DelogoBox(x = 0.70f, y = 0.82f, w = 0.25f, h = 0.12f))
            }
        }

        if (boxes.isEmpty()) {
            Text("Delogo Box မထည့်ရသေးပါ — အပေါ်က ခလုတ်တစ်ခုခု နှိပ်ထည့်ပါ။", color = TextSecondary, fontSize = 12.sp)
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                boxes.forEachIndexed { idx, box ->
                    FilterChip(
                        selected = box.id == activeId,
                        onClick = { onSelect(box.id) },
                        label = { Text("Box ${idx + 1}: ${box.mode.label}", fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentAmber,
                            selectedLabelColor = Color.Black
                        )
                    )
                }
            }

            val active = boxes.firstOrNull { it.id == activeId } ?: boxes.first()
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Mode ရွေးပါ:", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                TextButton(onClick = { onRemove(active.id) }, enabled = enabled) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = Color(0xFFEF4444), modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("ဖျက်မယ်", color = Color(0xFFEF4444), fontSize = 12.sp)
                }
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DelogoMode.entries.forEach { m ->
                    FilterChip(
                        selected = active.mode == m,
                        onClick = { onUpdate(active.id) { it.copy(mode = m) } },
                        enabled = enabled,
                        label = { Text(m.label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentAmber,
                            selectedLabelColor = Color.Black
                        )
                    )
                }
            }

            SliderRow("Strength (အား)", "${(active.strength * 100).roundToInt()}%", active.strength, 0.1f..1.0f, enabled) { v ->
                onUpdate(active.id) { it.copy(strength = v) }
            }
            SliderRow("Edge Softness (ဘောင်ချော)", "${(active.feather * 100).roundToInt()}%", active.feather, 0.0f..0.5f, enabled) { v ->
                onUpdate(active.id) { it.copy(feather = v) }
            }
            SliderRow("X (ဘယ်↔ညာ)", "${(active.x * 100).roundToInt()}%", active.x, 0.0f..0.95f, enabled) { v ->
                onUpdate(active.id) { it.copy(x = v) }
            }
            SliderRow("Y (အပေါ်↔အောက်)", "${(active.y * 100).roundToInt()}%", active.y, 0.0f..0.95f, enabled) { v ->
                onUpdate(active.id) { it.copy(y = v) }
            }
            SliderRow("Width (အကျယ်)", "${(active.w * 100).roundToInt()}%", active.w, 0.04f..0.95f, enabled) { v ->
                onUpdate(active.id) { it.copy(w = v) }
            }
            SliderRow("Height (အမြင့်)", "${(active.h * 100).roundToInt()}%", active.h, 0.04f..0.95f, enabled) { v ->
                onUpdate(active.id) { it.copy(h = v) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CropRatioTabSection(
    config: LabConfig,
    enabled: Boolean,
    onUpdate: ((LabConfig) -> LabConfig) -> Unit
) {
    SectionCard("Manual Crop & Aspect Ratio") {
        Text("Output Aspect Ratio:", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AspectRatioOption.entries.forEach { r ->
                FilterChip(
                    selected = config.aspectRatio == r,
                    onClick = { onUpdate { it.copy(aspectRatio = r) } },
                    enabled = enabled,
                    label = { Text(r.label, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AccentAmber,
                        selectedLabelColor = Color.Black
                    )
                )
            }
        }

        if (config.aspectRatio == AspectRatioOption.CUSTOM) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SliderRow("Ratio W", "${config.customRatioW.roundToInt()}", config.customRatioW, 1f..21f, enabled, Modifier.weight(1f)) { v ->
                    onUpdate { it.copy(customRatioW = v.roundToInt().toFloat().coerceAtLeast(1f)) }
                }
                SliderRow("Ratio H", "${config.customRatioH.roundToInt()}", config.customRatioH, 1f..21f, enabled, Modifier.weight(1f)) { v ->
                    onUpdate { it.copy(customRatioH = v.roundToInt().toFloat().coerceAtLeast(1f)) }
                }
            }
        }

        if (config.aspectRatio != AspectRatioOption.ORIGINAL) {
            Text("Ratio မကိုက်ရင် ဖြည့်နည်း (Fit Mode):", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RatioFitMode.entries.forEach { m ->
                    FilterChip(
                        selected = config.fitMode == m,
                        onClick = { onUpdate { it.copy(fitMode = m) } },
                        enabled = enabled,
                        label = { Text(m.label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentAmber,
                            selectedLabelColor = Color.Black
                        )
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Manual Crop Margins (Preview ဘောင်ဆွဲ၍လည်း ဖြတ်နိုင်)", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            TextButton(
                onClick = { onUpdate { it.copy(cropMargins = CropMargins()) } },
                enabled = enabled && !config.cropMargins.isZero
            ) {
                Text("Reset", fontSize = 11.sp)
            }
        }

        val c = config.cropMargins
        SliderRow("Left ဖြတ်", "${(c.left * 100).roundToInt()}%", c.left, 0f..0.40f, enabled) { v ->
            onUpdate { it.copy(cropMargins = it.cropMargins.copy(left = v).clamped()) }
        }
        SliderRow("Right ဖြတ်", "${(c.right * 100).roundToInt()}%", c.right, 0f..0.40f, enabled) { v ->
            onUpdate { it.copy(cropMargins = it.cropMargins.copy(right = v).clamped()) }
        }
        SliderRow("Top ဖြတ်", "${(c.top * 100).roundToInt()}%", c.top, 0f..0.40f, enabled) { v ->
            onUpdate { it.copy(cropMargins = it.cropMargins.copy(top = v).clamped()) }
        }
        SliderRow("Bottom ဖြတ်", "${(c.bottom * 100).roundToInt()}%", c.bottom, 0f..0.40f, enabled) { v ->
            onUpdate { it.copy(cropMargins = it.cropMargins.copy(bottom = v).clamped()) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TimelineTabSection(
    config: LabConfig,
    enabled: Boolean,
    onUpdate: ((LabConfig) -> LabConfig) -> Unit
) {
    SectionCard("Play / Freeze-Zoom / Skip / Speed") {
        SliderRow("Play အရှည်", "${"%.1f".format(config.playSec)}s", config.playSec, 0.5f..6.0f, enabled) { v ->
            onUpdate { it.copy(playSec = ((v * 10f).roundToInt() / 10f)) }
        }
        ToggleRow("Output Time နဲ့ တိုင်းမယ် (Speed ပြောင်းလည်း Play အရှည်မပြောင်း)", config.playIsOutputTime, enabled) { b ->
            onUpdate { it.copy(playIsOutputTime = b) }
        }

        SliderRow("Freeze-Zoom အရှည်", "${"%.1f".format(config.freezeSec)}s", config.freezeSec, 0.0f..3.0f, enabled) { v ->
            onUpdate { it.copy(freezeSec = ((v * 10f).roundToInt() / 10f)) }
        }
        if (config.freezeSec >= 0.15f) {
            SliderRow("Freeze Zoom Start", "${"%.2f".format(config.freezeZoomStart)}x", config.freezeZoomStart, 1.00f..1.30f, enabled) { v ->
                onUpdate { it.copy(freezeZoomStart = ((v * 20f).roundToInt() / 20f)) }
            }
            SliderRow("Freeze Zoom End", "${"%.2f".format(config.freezeZoomEnd)}x", config.freezeZoomEnd, 1.00f..1.40f, enabled) { v ->
                onUpdate { it.copy(freezeZoomEnd = ((v * 20f).roundToInt() / 20f)) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FreezeDirection.entries.forEach { d ->
                    FilterChip(
                        selected = config.freezeDirection == d,
                        onClick = { onUpdate { it.copy(freezeDirection = d) } },
                        enabled = enabled,
                        label = { Text(d.label, fontSize = 11.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentAmber,
                            selectedLabelColor = Color.Black
                        )
                    )
                }
            }
        }

        SliderRow("Frame Skip (Clip ကြား ကျော်ချိန်)", "${"%.1f".format(config.skipSec)}s", config.skipSec, 0.0f..6.0f, enabled) { v ->
            onUpdate { it.copy(skipSec = ((v * 10f).roundToInt() / 10f)) }
        }

        Text("In-Clip Frame Drop (ပြနေစဉ် Frame ဖြုတ်ချခြင်း):", color = TextPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0 to "Original", 20 to "20fps", 15 to "15fps", 12 to "12fps", 10 to "10fps").forEach { (fps, label) ->
                FilterChip(
                    selected = config.targetFps == fps,
                    onClick = { onUpdate { it.copy(targetFps = fps) } },
                    enabled = enabled,
                    label = { Text(label, fontSize = 11.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AccentAmber,
                        selectedLabelColor = Color.Black
                    )
                )
            }
        }

        SliderRow("Speed A", "${"%.2f".format(config.speed)}x", config.speed, 0.70f..1.40f, enabled) { v ->
            onUpdate { it.copy(speed = ((v * 20f).roundToInt() / 20f)) }
        }
        ToggleRow("Alternate Speed (Clip တိုင်း A / B တစ်လှည့်စီ)", config.alternateSpeedEnabled, enabled) { b ->
            onUpdate { it.copy(alternateSpeedEnabled = b) }
        }
        if (config.alternateSpeedEnabled) {
            SliderRow("Speed B", "${"%.2f".format(config.alternateSpeed)}x", config.alternateSpeed, 0.70f..1.40f, enabled) { v ->
                onUpdate { it.copy(alternateSpeed = ((v * 20f).roundToInt() / 20f)) }
            }
        }
        SliderRow("Random Jitter (အချိန်အတိုးအလျှော့)", "±${config.randomJitterPct}%", config.randomJitterPct.toFloat(), 0f..35f, enabled) { v ->
            onUpdate { it.copy(randomJitterPct = v.roundToInt()) }
        }
    }
}

@Composable
private fun VisualTabSection(
    config: LabConfig,
    enabled: Boolean,
    onUpdate: ((LabConfig) -> LabConfig) -> Unit
) {
    SectionCard("V3 Clean Card, Camera & Color") {
        ToggleRow("V3 Dynamic Inset Card (94% Proven • Rounded Card + Dissolve)", config.v3InsetEnabled, enabled) { b ->
            onUpdate { it.copy(v3InsetEnabled = b) }
        }
        if (config.v3InsetEnabled) {
            SliderRow("V3 Card Size", "${(config.v3CardScale * 100).roundToInt()}%", config.v3CardScale, 0.76f..0.94f, enabled) { v ->
                onUpdate { it.copy(v3CardScale = ((v * 100f).roundToInt() / 100f)) }
            }
            SliderRow("Cross-Dissolve (Cut ကြား ဖျော့ကူး)", "${config.v3DissolveMs}ms", config.v3DissolveMs.toFloat(), 0f..300f, enabled) { v ->
                onUpdate { it.copy(v3DissolveMs = ((v / 20f).roundToInt() * 20)) }
            }
            SliderRow("Temporal Frame Blend", "${(config.v3TemporalBlend * 100).roundToInt()}%", config.v3TemporalBlend, 0f..0.30f, enabled) { v ->
                onUpdate { it.copy(v3TemporalBlend = v) }
            }
            SliderRow("Micro-Grid Lattice", "${"%.1f".format(config.v3MicroGrid * 100)}%", config.v3MicroGrid, 0f..0.05f, enabled) { v ->
                onUpdate { it.copy(v3MicroGrid = v) }
            }
        }
        ToggleRow("Horizontal Mirror (တစ်ပုဒ်လုံး ဘယ်ညာလှန်)", config.mirrorHorizontal, enabled) { b ->
            onUpdate { it.copy(mirrorHorizontal = b) }
        }
        ToggleRow("Dynamic Camera (Zoom / Pan Drift Only)", config.dynamicCamera, enabled) { b ->
            onUpdate { it.copy(dynamicCamera = b) }
        }
        SliderRow("Base Zoom (ပုံသေချဲ့)", "${"%.2f".format(config.baseZoom)}x", config.baseZoom, 1.00f..1.35f, enabled) { v ->
            onUpdate { it.copy(baseZoom = ((v * 50f).roundToInt() / 50f)) }
        }
        SliderRow("Horizontal Squeeze / Stretch", "${"%.2f".format(config.squeezeX)}x", config.squeezeX, 0.90f..1.10f, enabled) { v ->
            onUpdate { it.copy(squeezeX = ((v * 50f).roundToInt() / 50f)) }
        }
        ToggleRow("Alternate Micro-Tilt (±0.9°)", config.alternateTilt, enabled) { b ->
            onUpdate { it.copy(alternateTilt = b) }
        }
        SliderRow("Rotation (စောင်း)", "${"%.1f".format(config.rotationDeg)}°", config.rotationDeg, -5f..5f, enabled) { v ->
            onUpdate { it.copy(rotationDeg = ((v * 10f).roundToInt() / 10f)) }
        }
        SliderRow("Brightness (အလင်း)", "${(config.brightness * 100).roundToInt()}%", config.brightness, -0.25f..0.25f, enabled) { v ->
            onUpdate { it.copy(brightness = v) }
        }
        SliderRow("Contrast (အရောင်အလင်းအမှောင်)", "${(config.contrast * 100).roundToInt()}%", config.contrast, -0.25f..0.25f, enabled) { v ->
            onUpdate { it.copy(contrast = v) }
        }
        SliderRow("Saturation (အရောင်စို)", "${config.saturation.roundToInt()}", config.saturation, -35f..35f, enabled) { v ->
            onUpdate { it.copy(saturation = v) }
        }
        SliderRow("Hue Shift (အရောင်တန်)", "${config.hueDeg.roundToInt()}°", config.hueDeg, -25f..25f, enabled) { v ->
            onUpdate { it.copy(hueDeg = v) }
        }
        SliderRow("Micro-Grain (Texture)", "${(config.microGrain * 100).roundToInt()}%", config.microGrain, 0f..0.10f, enabled) { v ->
            onUpdate { it.copy(microGrain = v) }
        }
        SliderRow("Vignette (ထောင့်မှောင်)", "${(config.vignette * 100).roundToInt()}%", config.vignette, 0f..0.75f, enabled) { v ->
            onUpdate { it.copy(vignette = v) }
        }
        SliderRow("Border Frame Inset", "${(config.borderInsetPct * 100).roundToInt()}%", config.borderInsetPct, 0f..0.12f, enabled) { v ->
            onUpdate { it.copy(borderInsetPct = v) }
        }
    }
}

@Composable
private fun PresetsTabSection(
    presets: List<SavedPreset>,
    batchIds: Set<String>,
    enabled: Boolean,
    onSave: (String) -> Unit,
    onLoad: (SavedPreset) -> Unit,
    onDelete: (SavedPreset) -> Unit,
    onToggleBatch: (String) -> Unit
) {
    var presetName by remember { mutableStateOf("") }

    SectionCard("Save & Load Custom Presets") {
        Text(
            text = "အခု Manual ချိန်ထားတဲ့ Delogo + Crop + Speed + Timeline အားလုံးကို Preset နာမည်နဲ့ သိမ်းထားနိုင်ပါတယ်။",
            color = TextSecondary,
            fontSize = 11.sp
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = presetName,
                onValueChange = { presetName = it },
                placeholder = { Text("Preset နာမည် (ဥပမာ TikTok_v1)", fontSize = 12.sp) },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = {
                    val clean = presetName.trim().ifBlank { "MyPreset_${presets.size + 1}" }
                    onSave(clean)
                    presetName = ""
                },
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Save", fontSize = 12.sp)
            }
        }

        Spacer(Modifier.height(4.dp))
        presets.forEach { preset ->
            val checked = preset.id in batchIds
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (checked) Color(0xFF1D2430) else Color(0xFF11161D)
                ),
                border = BorderStroke(1.dp, if (checked) AccentAmber else BorderDark),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = enabled) { onToggleBatch(preset.id) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { if (enabled) onToggleBatch(preset.id) },
                        colors = CheckboxDefaults.colors(checkedColor = AccentAmber, checkmarkColor = Color.Black)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(preset.name, color = TextPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        val c = preset.config
                        Text(
                            text = "Play ${c.playSec}s • Frz ${c.freezeSec}s • Skip ${c.skipSec}s • ${c.speed}x • ${if (c.targetFps > 0) "${c.targetFps}fps" else "OrigFPS"} • Delogo:${c.delogoBoxes.size}",
                            color = TextSecondary,
                            fontSize = 11.sp
                        )
                    }
                    OutlinedButton(
                        onClick = { onLoad(preset) },
                        enabled = enabled,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(32.dp)
                    ) {
                        Text("Load", fontSize = 11.sp)
                    }
                    if (!preset.isBuiltIn) {
                        IconButton(onClick = { onDelete(preset) }, enabled = enabled) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFFEF4444), modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardDark),
        border = BorderStroke(1.dp, BorderDark),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(title, color = AccentAmber, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            content()
        }
    }
}

@Composable
private fun SmallActionButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        border = BorderStroke(1.dp, AccentAmber),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        modifier = Modifier.height(32.dp)
    ) {
        Icon(Icons.Default.Add, contentDescription = null, tint = AccentAmber, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, color = TextPrimary, fontSize = 11.sp)
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    modifier: Modifier = Modifier.fillMaxWidth(),
    onChange: (Float) -> Unit
) {
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = TextSecondary, fontSize = 12.sp)
            Text(valueText, color = AccentAmber, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            enabled = enabled
        )
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun ExportResultCard(
    output: RenderPatternOutput,
    onPlay: () -> Unit,
    onShare: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF132219)),
        border = BorderStroke(1.dp, AccentGreen),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = AccentGreen, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${output.label} — ${formatMs(output.outputDurationMs)} (${"%.1f".format(output.elapsedSec)}s)",
                    color = TextPrimary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Text(
                    text = "${output.savedRelativePath} • ${output.playClips} play / ${output.freezeClips} freeze",
                    color = TextSecondary,
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onPlay) {
                Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = AccentAmber)
            }
            IconButton(onClick = onShare) {
                Icon(Icons.Default.Share, contentDescription = "Share", tint = TextPrimary)
            }
        }
    }
}

@Composable
private fun BottomActionBar(
    state: CidLabUiState,
    onExportManual: () -> Unit,
    onExportBatch: () -> Unit,
    onCancel: () -> Unit
) {
    Surface(color = CardDark, border = BorderStroke(1.dp, BorderDark)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (state.renderStatusText.isNotBlank()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = state.renderStatusText,
                        color = if (state.isRendering) AccentAmber else AccentGreen,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.isRendering) {
                        TextButton(onClick = onCancel, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Text("ရပ်မယ်", color = Color(0xFFEF4444), fontSize = 12.sp)
                        }
                    }
                }
            }
            if (state.isRendering) {
                LinearProgressIndicator(
                    progress = { (state.renderProgress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = AccentAmber,
                    trackColor = BorderDark
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.batchPresetIds.isNotEmpty() && !state.isRendering) {
                    OutlinedButton(
                        onClick = onExportBatch,
                        enabled = state.videoMeta != null,
                        border = BorderStroke(1.dp, AccentAmber),
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                    ) {
                        Text("Batch (${state.batchPresetIds.size})", color = AccentAmber, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }
                Button(
                    onClick = onExportManual,
                    enabled = !state.isRendering && state.videoMeta != null,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.Black),
                    modifier = Modifier
                        .weight(1.4f)
                        .height(46.dp)
                ) {
                    Text(
                        text = if (state.isRendering) {
                            "Render (${state.batchIndex}/${state.batchTotal})..."
                        } else {
                            "Manual Setting နဲ့ ထုတ်မယ်"
                        },
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60
    val s = totalSec % 60
    return "%d:%02d".format(m, s)
}
