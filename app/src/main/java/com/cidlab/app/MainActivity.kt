package com.cidlab.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.cidlab.app.engine.CidPattern
import com.cidlab.app.engine.CidPatternCatalog
import com.cidlab.app.engine.RenderPatternOutput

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CidLabScreen(vm: CidLabViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var showCustom by remember { mutableStateOf(false) }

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
                onStartBatch = { vm.startBatchRender() },
                onCancel = { vm.cancelRender() }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column(modifier = Modifier.padding(bottom = 4.dp)) {
                    Text(
                        text = "CID Test Lab",
                        color = TextPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Video-only Anti-CID Pattern Tester (TTS မပါ • Audio Mute)",
                        color = TextSecondary,
                        fontSize = 13.sp
                    )
                }
            }

            // Step 1: Video Picker & Test Window
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CardDark),
                    border = BorderStroke(1.dp, BorderDark),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Movie, contentDescription = null, tint = AccentAmber)
                                Spacer(Modifier.width(8.dp))
                                Text("၁။ စမ်းမယ့် ဗီဒီယို ရွေးပါ", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = { videoPicker.launch("video/*") },
                                enabled = !state.isRendering,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text(if (state.videoMeta == null) "ဗီဒီယို ရွေးမယ်" else "ပြောင်းရွေးမယ်", fontSize = 13.sp)
                            }
                        }

                        state.videoMeta?.let { meta ->
                            Surface(
                                color = Color(0xFF1F2630),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp)) {
                                    Text(
                                        text = meta.displayName,
                                        color = TextPrimary,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "အရှည်: ${formatMs(meta.durationMs)} • ${meta.width}x${meta.height} (Export 720p max)",
                                        color = TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }

                        Text("စမ်းမယ့် အပိုင်းအရှည် (မြန်မြန်စမ်းချင်ရင် 30s/60s ရွေးပါ):", color = TextSecondary, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TestWindowOption.entries.forEach { opt ->
                                FilterChip(
                                    selected = state.testWindow == opt,
                                    onClick = { vm.setTestWindow(opt) },
                                    enabled = !state.isRendering,
                                    label = { Text(opt.label, fontSize = 12.sp) },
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

            // Error banner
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
                            fontSize = 13.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // Completed Exports (if any)
            if (state.outputs.isNotEmpty()) {
                item {
                    Text(
                        text = "ထုတ်ပြီးသား ဗီဒီယိုများ (${state.outputs.size}) — Movies/CIDLab",
                        color = AccentGreen,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                }
                items(state.outputs, key = { "${it.pattern.code}_${it.savedRelativePath}" }) { out ->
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
                            runCatching { context.startActivity(Intent.createChooser(intent, "Share ${out.pattern.code}")) }
                        }
                    )
                }
            }

            // Step 2: Pattern Selection Header + Quick Group Buttons
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "၂။ စမ်းမယ့် Pattern တွေ ရွေးပါ (${state.selectedPatternIds.size}/${CidPatternCatalog.presets.size})",
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        QuickSelectButton("P01 တစ်ခုတည်း", !state.isRendering) {
                            vm.selectPresetGroup(setOf(CidPatternCatalog.presets.first().id))
                        }
                        QuickSelectButton("Top 5 (P01–P05)", !state.isRendering) {
                            vm.selectPresetGroup(CidPatternCatalog.presets.take(5).map { it.id }.toSet())
                        }
                        QuickSelectButton("Speed များ (P06–P08,P12)", !state.isRendering) {
                            vm.selectPresetGroup(setOf("p06_slow085", "p07_slow075", "p08_fast112", "p12_alt_speed"))
                        }
                        QuickSelectButton("အကုန်ရွေး", !state.isRendering) {
                            vm.selectPresetGroup(CidPatternCatalog.presets.map { it.id }.toSet())
                        }
                        QuickSelectButton("Clear", !state.isRendering) {
                            vm.selectPresetGroup(emptySet())
                        }
                    }
                }
            }

            // Pattern Preset List
            items(CidPatternCatalog.presets, key = { it.id }) { pattern ->
                val checked = pattern.id in state.selectedPatternIds
                PatternCard(
                    pattern = pattern,
                    checked = checked,
                    enabled = !state.isRendering,
                    onToggle = { vm.togglePattern(pattern.id) }
                )
            }

            // Custom Pattern Builder
            item {
                CustomPatternCard(
                    expanded = showCustom,
                    onToggleExpand = { showCustom = !showCustom },
                    draft = state.customDraft,
                    enabled = !state.isRendering,
                    onDraftChange = { vm.updateCustomDraft(it) },
                    onRenderCustom = { vm.startCustomRender() }
                )
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun QuickSelectButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        border = BorderStroke(1.dp, BorderDark),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
        modifier = Modifier.height(32.dp)
    ) {
        Text(label, color = TextPrimary, fontSize = 11.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PatternCard(
    pattern: CidPattern,
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (checked) Color(0xFF1C232E) else CardDark
        ),
        border = BorderStroke(1.dp, if (checked) AccentAmber else BorderDark),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onToggle)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Checkbox(
                checked = checked,
                onCheckedChange = { if (enabled) onToggle() },
                colors = CheckboxDefaults.colors(checkedColor = AccentAmber, checkmarkColor = Color.Black)
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = if (checked) AccentAmber else Color(0xFF2B323C),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = pattern.code,
                            color = if (checked) Color.Black else TextPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = pattern.title,
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(text = pattern.subtitle, color = TextSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    MiniTag("Play ${"%.2f".format(pattern.playSourceMs / 1000.0)}s")
                    MiniTag("Freeze ${"%.1f".format(pattern.freezeMs / 1000.0)}s")
                    MiniTag("Skip ${"%.1f".format(pattern.skipMs / 1000.0)}s")
                    val spd = if (pattern.alternateSpeed != null) {
                        "${pattern.speed}x/${pattern.alternateSpeed}x"
                    } else {
                        "${pattern.speed}x"
                    }
                    MiniTag("Speed $spd")
                    if (pattern.mirrorHorizontal) MiniTag("Mirror")
                    if (pattern.dynamicCamera) MiniTag("DynCam")
                    if (pattern.colorAndCrop) MiniTag("Color+Crop")
                    if (pattern.randomRhythm) MiniTag("Random")
                }
            }
        }
    }
}

@Composable
private fun MiniTag(text: String) {
    Surface(
        color = Color(0xFF252C37),
        shape = RoundedCornerShape(5.dp)
    ) {
        Text(
            text = text,
            color = Color(0xFFC9D1D9),
            fontSize = 10.sp,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun CustomPatternCard(
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    draft: CustomPatternDraft,
    enabled: Boolean,
    onDraftChange: ((CustomPatternDraft) -> CustomPatternDraft) -> Unit,
    onRenderCustom: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = CardDark),
        border = BorderStroke(1.dp, BorderDark),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = AccentAmber)
                    Spacer(Modifier.width(8.dp))
                    Text("Custom Pattern (ကိုယ်တိုင်ချိန်မယ်)", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                }
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = TextSecondary
                )
            }

            if (expanded) {
                Spacer(Modifier.height(10.dp))
                SliderRow("Play အရှည်", "${"%.1f".format(draft.playSec)}s", draft.playSec, 1.0f..4.0f, enabled) { v ->
                    onDraftChange { it.copy(playSec = (v * 10f).toInt() / 10f) }
                }
                SliderRow("Freeze-Zoom အရှည်", "${"%.1f".format(draft.freezeSec)}s", draft.freezeSec, 0.0f..2.0f, enabled) { v ->
                    onDraftChange { it.copy(freezeSec = (v * 10f).toInt() / 10f) }
                }
                SliderRow("Frame Skip (ကျော်မယ့်အချိန်)", "${"%.1f".format(draft.skipSec)}s", draft.skipSec, 0.0f..2.5f, enabled) { v ->
                    onDraftChange { it.copy(skipSec = (v * 10f).toInt() / 10f) }
                }
                SliderRow("Video Speed", "${"%.2f".format(draft.speed)}x", draft.speed, 0.70f..1.25f, enabled) { v ->
                    onDraftChange { it.copy(speed = (v * 20f).toInt() / 20f) }
                }
                SliderRow("Freeze Zoom-In", "${"%.2f".format(draft.freezeZoomEnd)}x", draft.freezeZoomEnd, 1.00f..1.25f, enabled) { v ->
                    onDraftChange { it.copy(freezeZoomEnd = (v * 20f).toInt() / 20f) }
                }

                ToggleRow("Horizontal Mirror (ဘယ်ညာလှန်)", draft.mirror, enabled) { b ->
                    onDraftChange { it.copy(mirror = b) }
                }
                ToggleRow("Dynamic Camera (Zoom/Pan/Tilt)", draft.dynamicCamera, enabled) { b ->
                    onDraftChange { it.copy(dynamicCamera = b) }
                }
                ToggleRow("Color + 6% Crop", draft.colorAndCrop, enabled) { b ->
                    onDraftChange { it.copy(colorAndCrop = b) }
                }

                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = onRenderCustom,
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Custom Pattern ထုတ်မယ်")
                }
            }
        }
    }
}

@Composable
private fun SliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onChange: (Float) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, color = TextSecondary, fontSize = 12.sp)
            Text(valueText, color = AccentAmber, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
        }
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            enabled = enabled
        )
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = TextPrimary, fontSize = 13.sp)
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
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = AccentGreen, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${output.pattern.code} — ${formatMs(output.outputDurationMs)} (${"%.1f".format(output.elapsedSec)}s)",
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
    onStartBatch: () -> Unit,
    onCancel: () -> Unit
) {
    Surface(
        color = CardDark,
        border = BorderStroke(1.dp, BorderDark)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
            Button(
                onClick = onStartBatch,
                enabled = !state.isRendering && state.videoMeta != null && state.selectedPatternIds.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = AccentAmber, contentColor = Color.Black),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                val count = state.selectedPatternIds.size
                Text(
                    text = if (state.isRendering) {
                        "Render လုပ်နေသည် (${state.batchIndex}/${state.batchTotal})..."
                    } else {
                        "ရွေးထားတဲ့ Pattern ($count ခု) ဗီဒီယိုထုတ်မယ်"
                    },
                    fontWeight = FontWeight.Bold
                )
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
