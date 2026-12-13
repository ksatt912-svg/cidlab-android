package com.cidlab.app

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cidlab.app.engine.CropMargins
import com.cidlab.app.engine.DelogoBox
import com.cidlab.app.engine.DelogoMode
import kotlin.math.abs

private enum class DragTarget {
    NONE,
    MOVE_DELOGO,
    RESIZE_DELOGO,
    CROP_LEFT,
    CROP_RIGHT,
    CROP_TOP,
    CROP_BOTTOM
}

@Composable
fun InteractiveVideoPreview(
    bitmap: Bitmap?,
    videoWidth: Int,
    videoHeight: Int,
    delogoBoxes: List<DelogoBox>,
    activeDelogoId: String?,
    cropMargins: CropMargins,
    cropInteractive: Boolean,
    mirrorHorizontal: Boolean,
    onSelectDelogo: (String) -> Unit,
    onUpdateDelogo: (String, (DelogoBox) -> DelogoBox) -> Unit,
    onUpdateCrop: ((CropMargins) -> CropMargins) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeAspect = (videoWidth.toFloat() / videoHeight.coerceAtLeast(1).toFloat()).coerceIn(0.45f, 2.2f)
    var canvasSize by remember { mutableStateOf(IntSize(1, 1)) }
    val latestBoxes by rememberUpdatedState(delogoBoxes)
    val latestActiveId by rememberUpdatedState(activeDelogoId)
    val latestCrop by rememberUpdatedState(cropMargins)
    val latestCropMode by rememberUpdatedState(cropInteractive)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 160.dp, max = 280.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0A0D12)),
        contentAlignment = Alignment.Center
    ) {
        if (bitmap == null) {
            Text(
                text = "Preview Frame မရရှိသေးပါ",
                color = Color(0xFF8B949E),
                fontSize = 12.sp
            )
            return@Box
        }

        val imgBmp = remember(bitmap) { bitmap.asImageBitmap() }
        var dragTarget by remember { mutableStateOf(DragTarget.NONE) }
        var draggingBoxId by remember { mutableStateOf<String?>(null) }

        Box(
            modifier = Modifier
                .aspectRatio(safeAspect)
                .fillMaxSize()
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val w = canvasSize.width.toFloat().coerceAtLeast(1f)
                        val h = canvasSize.height.toFloat().coerceAtLeast(1f)
                        val nx = offset.x / w
                        val ny = offset.y / h
                        val hit = latestBoxes.lastOrNull { b ->
                            nx in (b.x - 0.02f)..(b.x + b.w + 0.03f) &&
                                ny in (b.y - 0.02f)..(b.y + b.h + 0.03f)
                        }
                        if (hit != null) onSelectDelogo(hit.id)
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { start ->
                            val w = canvasSize.width.toFloat().coerceAtLeast(1f)
                            val h = canvasSize.height.toFloat().coerceAtLeast(1f)
                            val nx = start.x / w
                            val ny = start.y / h

                            // 1. Check active Delogo box resize handle first (bottom-right corner)
                            val active = latestBoxes.firstOrNull { it.id == latestActiveId }
                                ?: latestBoxes.lastOrNull()
                            if (active != null) {
                                val hx = active.x + active.w
                                val hy = active.y + active.h
                                if (abs(nx - hx) < 0.07f && abs(ny - hy) < 0.09f) {
                                    dragTarget = DragTarget.RESIZE_DELOGO
                                    draggingBoxId = active.id
                                    onSelectDelogo(active.id)
                                    return@detectDragGestures
                                }
                            }

                            // 2. Check hitting any Delogo box body to move
                            val hitBox = latestBoxes.lastOrNull { b ->
                                nx in b.x..(b.x + b.w) && ny in b.y..(b.y + b.h)
                            }
                            if (hitBox != null) {
                                dragTarget = DragTarget.MOVE_DELOGO
                                draggingBoxId = hitBox.id
                                onSelectDelogo(hitBox.id)
                                return@detectDragGestures
                            }

                            // 3. Check crop edges when Crop & Ratio tab is active (or near crop edge)
                            if (latestCropMode) {
                                val c = latestCrop
                                val leftX = c.left
                                val rightX = 1f - c.right
                                val topY = c.top
                                val bottomY = 1f - c.bottom
                                dragTarget = when {
                                    abs(nx - leftX) < 0.08f -> DragTarget.CROP_LEFT
                                    abs(nx - rightX) < 0.08f -> DragTarget.CROP_RIGHT
                                    abs(ny - topY) < 0.09f -> DragTarget.CROP_TOP
                                    abs(ny - bottomY) < 0.09f -> DragTarget.CROP_BOTTOM
                                    else -> DragTarget.NONE
                                }
                            } else {
                                dragTarget = DragTarget.NONE
                            }
                        },
                        onDragEnd = {
                            dragTarget = DragTarget.NONE
                            draggingBoxId = null
                        },
                        onDragCancel = {
                            dragTarget = DragTarget.NONE
                            draggingBoxId = null
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            val w = canvasSize.width.toFloat().coerceAtLeast(1f)
                            val h = canvasSize.height.toFloat().coerceAtLeast(1f)
                            val dx = dragAmount.x / w
                            val dy = dragAmount.y / h
                            val boxId = draggingBoxId

                            when (dragTarget) {
                                DragTarget.MOVE_DELOGO -> if (boxId != null) {
                                    onUpdateDelogo(boxId) { b ->
                                        b.copy(
                                            x = (b.x + dx).coerceIn(0f, 1f - b.w),
                                            y = (b.y + dy).coerceIn(0f, 1f - b.h)
                                        )
                                    }
                                }
                                DragTarget.RESIZE_DELOGO -> if (boxId != null) {
                                    onUpdateDelogo(boxId) { b ->
                                        b.copy(w = b.w + dx, h = b.h + dy)
                                    }
                                }
                                DragTarget.CROP_LEFT -> onUpdateCrop { c -> c.copy(left = c.left + dx).clamped() }
                                DragTarget.CROP_RIGHT -> onUpdateCrop { c -> c.copy(right = c.right - dx).clamped() }
                                DragTarget.CROP_TOP -> onUpdateCrop { c -> c.copy(top = c.top + dy).clamped() }
                                DragTarget.CROP_BOTTOM -> onUpdateCrop { c -> c.copy(bottom = c.bottom - dy).clamped() }
                                DragTarget.NONE -> Unit
                            }
                        }
                    )
                }
        ) {
            Image(
                bitmap = imgBmp,
                contentDescription = "Preview",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )

            Canvas(modifier = Modifier.fillMaxSize()) {
                val cw = size.width
                val ch = size.height

                // Draw Crop Overlay (darkened cropped-out margins + dashed crop frame)
                val cl = cropMargins.left * cw
                val ct = cropMargins.top * ch
                val cr = (1f - cropMargins.right) * cw
                val cb = (1f - cropMargins.bottom) * ch
                val shade = Color(0x99000000)

                if (cl > 1f) drawRect(shade, Offset(0f, 0f), Size(cl, ch))
                if (cw - cr > 1f) drawRect(shade, Offset(cr, 0f), Size(cw - cr, ch))
                if (ct > 1f) drawRect(shade, Offset(cl, 0f), Size((cr - cl).coerceAtLeast(0f), ct))
                if (ch - cb > 1f) drawRect(shade, Offset(cl, cb), Size((cr - cl).coerceAtLeast(0f), ch - cb))

                if (!cropMargins.isZero || cropInteractive) {
                    drawRect(
                        color = Color(0xFF38BDF8),
                        topLeft = Offset(cl, ct),
                        size = Size((cr - cl).coerceAtLeast(4f), (cb - ct).coerceAtLeast(4f)),
                        style = Stroke(
                            width = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                        )
                    )
                }

                // Draw Delogo Boxes
                delogoBoxes.forEach { box ->
                    val isSelected = box.id == activeDelogoId
                    val bx = box.x * cw
                    val by = box.y * ch
                    val bw = box.w * cw
                    val bh = box.h * ch
                    val fill = when (box.mode) {
                        DelogoMode.TRUE_DELOGO -> Color(0x55F59E0B)
                        DelogoMode.GAUSSIAN_BLUR -> Color(0x5538BDF8)
                        DelogoMode.MOSAIC -> Color(0x55A855F7)
                    }
                    val border = if (isSelected) Color(0xFFF59E0B) else Color(0xAAFFFFFF)
                    drawRect(fill, Offset(bx, by), Size(bw, bh))
                    drawRect(border, Offset(bx, by), Size(bw, bh), style = Stroke(width = if (isSelected) 2.5.dp.toPx() else 1.5.dp.toPx()))

                    // Resize handle at bottom-right corner
                    if (isSelected) {
                        drawCircle(
                            color = Color(0xFFF59E0B),
                            radius = 7.dp.toPx(),
                            center = Offset(bx + bw, by + bh)
                        )
                    }
                }
            }

            if (mirrorHorizontal) {
                Text(
                    text = "MIRROR ON",
                    color = Color(0xFFF59E0B),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .background(Color(0xAA000000), RoundedCornerShape(4.dp))
                )
            }
        }
    }
}
