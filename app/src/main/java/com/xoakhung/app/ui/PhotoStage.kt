package com.xoakhung.app.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.xoakhung.app.AppModel
import com.xoakhung.app.Photo
import com.xoakhung.app.PhotoItem
import com.xoakhung.app.core.Insets
import com.xoakhung.app.core.Side
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Phép chiếu từ pixel ảnh gốc ra màn hình. [cut] = 0: thấy cả ảnh, 1: chỉ còn phần giữ lại. */
private class View(canvas: Size, photo: Photo, keep: Rect, cut: Float, zoom: Float, pan: Offset, pad: Float) {
    private val room = Size(canvas.width - pad * 2, canvas.height - pad * 2)
    private val whole = min(room.width / photo.width, room.height / photo.height)
    private val kept = min(room.width / keep.width, room.height / keep.height)
    val scale = lerp(whole, kept, cut) * zoom
    private val cx = lerp(photo.width / 2f, keep.center.x, cut)
    private val cy = lerp(photo.height / 2f, keep.center.y, cut)
    private val origin = Offset(canvas.width / 2 + pan.x - cx * scale, canvas.height / 2 + pan.y - cy * scale)

    fun x(px: Float) = origin.x + px * scale
    fun y(px: Float) = origin.y + px * scale
    fun rect(r: Rect) = Rect(x(r.left), y(r.top), x(r.right), y(r.bottom))
}

private fun Insets.keep(p: Photo) = Rect(left.toFloat(), top.toFloat(), (p.width - right).toFloat(), (p.height - bottom).toFloat())

@Composable
fun rememberPreview(model: AppModel, photo: Photo): ImageBitmap {
    val thumb = remember(photo) { photo.thumbnail.asImageBitmap() }
    val sharp by produceState<Bitmap?>(null, photo) {
        value = withContext(Dispatchers.IO) { runCatching { model.store.preview(photo) }.getOrNull() }
    }
    return remember(sharp, thumb) { sharp?.asImageBitmap() ?: thumb }
}

@Composable
fun PhotoStage(
    model: AppModel, item: PhotoItem, photo: Photo, active: Boolean,
    adjusting: Boolean, showOriginal: Boolean, selected: Side, onSelect: (Side) -> Unit,
) {
    val image = rememberPreview(model, photo)
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val insets = item.insets

    var holding by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf(false) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }

    var gliding by remember { mutableStateOf<Job?>(null) }
    fun zoomTo(target: Float, at: Offset) {
        val z = zoom
        val p = pan
        gliding = scope.launch { animate(0f, 1f, animationSpec = settle()) { v, _ -> zoom = lerp(z, target, v).coerceAtLeast(1f); pan = lerp(p, at, v) } }
    }

    // Cạnh đang kéo bám sát ngón tay; các thay đổi khác (hút, +/-, áp dụng loạt) thì trượt êm.
    val glide = if (dragging) snap() else spring<Float>(stiffness = Spring.StiffnessMediumLow)
    val left by animateFloatAsState(insets.left.toFloat(), glide, label = "left")
    val top by animateFloatAsState(insets.top.toFloat(), glide, label = "top")
    val right by animateFloatAsState(insets.right.toFloat(), glide, label = "right")
    val bottom by animateFloatAsState(insets.bottom.toFloat(), glide, label = "bottom")

    val cut = remember { Animatable(if (item.revealed) 1f else 0f) }
    val scan = remember { Animatable(0f) }
    val whole = adjusting || showOriginal || holding
    LaunchedEffect(whole, active) {
        if (!active) return@LaunchedEffect
        if (!item.revealed) {
            if (!insets.isEmpty) {
                delay(150)
                scan.animateTo(1f, tween(750, easing = FastOutSlowInEasing))
                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                delay(120)
            }
            item.revealed = true
        } else {
            scan.snapTo(0f) // đường quét chỉ dành cho lần cắt đầu tiên
        }
        if (whole) cut.animateTo(0f, spring(stiffness = 500f)) else cut.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 170f))
    }
    LaunchedEffect(adjusting, active) { if (adjusting || !active) { zoom = 1f; pan = Offset.Zero } }
    val handles by animateFloatAsState(if (adjusting) 1f else 0f, label = "handles")

    val currentInsets by rememberUpdatedState(insets)
    val accent = MaterialTheme.colorScheme.primary
    val surface = MaterialTheme.colorScheme.background

    val adjustGestures = Modifier.systemGestureExclusion().pointerInput(item) {
        val reach = 44.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown()
            val view = View(Size(size.width.toFloat(), size.height.toFloat()), photo, currentInsets.keep(photo), 0f, 1f, Offset.Zero, ADJUST_PAD.toPx())
            val r = view.rect(currentInsets.keep(photo))
            val p = down.position
            val (side, distance) = listOf(
                Side.Left to abs(p.x - r.left), Side.Right to abs(p.x - r.right),
                Side.Top to abs(p.y - r.top), Side.Bottom to abs(p.y - r.bottom),
            ).minBy { it.second }
            if (distance > reach) return@awaitEachGesture
            down.consume()
            onSelect(side)
            val start = currentInsets
            var moved = Offset.Zero
            var last = start[side]
            do {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                moved += change.positionChange()
                change.consume()
                if (!dragging && moved.getDistance() < viewConfiguration.touchSlop) continue
                dragging = true
                finger = change.position
                val delta = when (side) {
                    Side.Left -> moved.x; Side.Right -> -moved.x; Side.Top -> moved.y; Side.Bottom -> -moved.y
                } / view.scale
                val value = photo.clampInset(start, side, (start[side] + delta).roundToInt())
                val target = photo.detected[side]
                if (value != last) {
                    if ((last < target) != (value < target) || value == target) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    last = value
                    model.adjust(item, start.with(side, value))
                }
            } while (event.changes.any { it.pressed })
            if (dragging) {
                dragging = false
                model.snap(item, side) { haptic.performHapticFeedback(HapticFeedbackType.Confirm) }
            }
        }
    }

    val viewGestures = Modifier.pointerInput(item) {
        var lastTap = 0L
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            gliding?.cancel()
            var travelled = 0f
            var multi = false
            val hold = scope.launch { delay(160); if (zoom == 1f) holding = true }
            do {
                val event = awaitPointerEvent(PointerEventPass.Main)
                travelled += event.calculatePan().getDistance()
                if (event.changes.count { it.pressed } > 1) multi = true
                if (multi || (travelled > viewConfiguration.touchSlop && !holding)) hold.cancel()
                if (multi || zoom > 1f) {
                    holding = false
                    val next = (zoom * event.calculateZoom()).coerceIn(1f, 8f)
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val c = event.calculateCentroid(useCurrent = false)
                    if (c != Offset.Unspecified) {
                        val limit = Offset(size.width * (next - 1) / 2, size.height * (next - 1) / 2)
                        val moved = (pan - (c - center)) * (next / zoom) + (c - center) + event.calculatePan()
                        pan = Offset(moved.x.coerceIn(-limit.x, limit.x), moved.y.coerceIn(-limit.y, limit.y))
                    }
                    zoom = next
                    event.changes.forEach { it.consume() }
                } else if (holding) event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
            hold.cancel()
            val tap = !holding && !multi && travelled < viewConfiguration.touchSlop
            holding = false
            if (tap && down.uptimeMillis - lastTap < 300) { // chạm đúp: phóng to 3 lần quanh điểm chạm
                if (zoom > 1f) zoomTo(1f, Offset.Zero) else zoomTo(3f, (Offset(size.width / 2f, size.height / 2f) - down.position) * 2f)
                lastTap = 0L
            } else lastTap = if (tap) down.uptimeMillis else 0L
        }
    }

    Canvas(
        Modifier.fillMaxSize().clipToBounds()
            .then(if (adjusting) adjustGestures else viewGestures)
            .semantics { contentDescription = if (cut.targetValue == 1f) "Ảnh sau khi xóa khung" else "Ảnh gốc còn khung" },
    ) {
        val keep = Rect(left, top, photo.width - right, photo.height - bottom)
        val pad = lerp(VIEW_PAD.toPx(), ADJUST_PAD.toPx(), handles)
        val c = cut.value
        val view = View(size, photo, keep, c, zoom, pan, pad)
        val full = Rect(0f, 0f, photo.width.toFloat(), photo.height.toFloat())

        if (c <= 0.001f) {
            piece(image, photo, view, full)
        } else {
            // Bốn dải khung rời ra khỏi ảnh; dải dưới vừa rơi vừa nghiêng.
            val gone = c.coerceIn(0f, 1f)
            val alpha = (1f - gone * 1.15f).coerceIn(0f, 1f)
            if (alpha > 0f) {
                val far = size.minDimension * 0.35f * gone * gone
                if (top > 0) piece(image, photo, view, Rect(0f, 0f, full.right, keep.top), Offset(0f, -far), 0f, alpha)
                if (left > 0) piece(image, photo, view, Rect(0f, keep.top, keep.left, keep.bottom), Offset(-far, 0f), 0f, alpha)
                if (right > 0) piece(image, photo, view, Rect(keep.right, keep.top, full.right, keep.bottom), Offset(far, 0f), 0f, alpha)
                if (bottom > 0) piece(image, photo, view, Rect(0f, keep.bottom, full.right, full.bottom), Offset(0f, far * 1.6f), 9f * gone, alpha)
            }
            piece(image, photo, view, keep)
        }

        val edge = view.rect(keep)
        if (scan.value > 0f && c < 0.5f && !adjusting) {
            val all = view.rect(full)
            val fade = (1f - c * 4f).coerceIn(0f, 1f)
            val y = lerp(all.top, edge.bottom, scan.value)
            val tail = min(120.dp.toPx(), y - all.top)
            if (tail > 0f) drawRect(
                Brush.verticalGradient(listOf(accent.copy(alpha = 0f), accent.copy(alpha = 0.30f * fade)), y - tail, y),
                Offset(all.left, y - tail), Size(all.width, tail),
            )
            drawLine(accent.copy(alpha = fade), Offset(all.left, y), Offset(all.right, y), 2.5.dp.toPx())
        }

        if (handles > 0f) {
            drawHandles(view.rect(full), edge, selected, accent, surface, handles)
            if (dragging) drawLoupe(image, photo, keep, selected, finger, view, accent, surface)
        }
    }
}

private val VIEW_PAD = 16.dp
private val ADJUST_PAD = 32.dp

fun Photo.clampInset(insets: Insets, side: Side, value: Int): Int {
    val opposite = when (side) {
        Side.Left -> width - insets.right; Side.Right -> width - insets.left
        Side.Top -> height - insets.bottom; Side.Bottom -> height - insets.top
    }
    return value.coerceIn(0, (opposite - 32).coerceAtLeast(0))
}

/** Vẽ một phần ảnh ([part], tính theo pixel ảnh gốc), có thể dịch và nghiêng. */
private fun DrawScope.piece(
    image: ImageBitmap, photo: Photo, view: View, part: Rect,
    shift: Offset = Offset.Zero, tilt: Float = 0f, alpha: Float = 1f,
) {
    val r = view.rect(part)
    withTransform({
        translate(shift.x, shift.y)
        rotate(tilt, r.topLeft)
        clipRect(r.left, r.top, r.right, r.bottom)
        translate(view.x(0f), view.y(0f))
        scale(view.scale * photo.width / image.width, view.scale * photo.height / image.height, Offset.Zero)
    }) { drawImage(image, alpha = alpha, filterQuality = FilterQuality.Medium) }
}

private fun DrawScope.drawHandles(all: Rect, edge: Rect, selected: Side, accent: Color, surface: Color, alpha: Float) {
    val shade = accent.copy(alpha = 0.34f * alpha)
    drawRect(shade, all.topLeft, Size(all.width, edge.top - all.top))
    drawRect(shade, Offset(all.left, edge.bottom), Size(all.width, all.bottom - edge.bottom))
    drawRect(shade, Offset(all.left, edge.top), Size(edge.left - all.left, edge.height))
    drawRect(shade, Offset(edge.right, edge.top), Size(all.right - edge.right, edge.height))
    for (side in Side.entries) {
        val (a, b) = when (side) {
            Side.Left -> edge.topLeft to edge.bottomLeft
            Side.Right -> edge.topRight to edge.bottomRight
            Side.Top -> edge.topLeft to edge.topRight
            Side.Bottom -> edge.bottomLeft to edge.bottomRight
        }
        val on = side == selected
        drawLine(accent.copy(alpha = alpha), a, b, (if (on) 2.5.dp else 1.5.dp).toPx())
        val mid = (a + b) / 2f
        val dir = (b - a) / (b - a).getDistance().coerceAtLeast(1f)
        val half = dir * (if (on) 20.dp else 15.dp).toPx()
        drawLine(surface.copy(alpha = alpha), mid - half, mid + half, 11.dp.toPx(), StrokeCap.Round)
        drawLine(accent.copy(alpha = alpha), mid - half, mid + half, (if (on) 7.dp else 5.dp).toPx(), StrokeCap.Round)
    }
}

/** Kính lúp đặt xa ngón tay, phóng to đúng chỗ cạnh đang kéo đi qua. */
private fun DrawScope.drawLoupe(
    image: ImageBitmap, photo: Photo, keep: Rect, side: Side, finger: Offset, view: View, accent: Color, surface: Color,
) {
    val radius = 62.dp.toPx()
    val margin = 14.dp.toPx()
    val center = Offset(
        if (finger.x > size.width / 2) radius + margin else size.width - radius - margin,
        if (finger.y > size.height / 2) radius + margin else size.height - radius - margin,
    )
    val at = Offset(
        when (side) { Side.Left -> keep.left; Side.Right -> keep.right; else -> ((finger.x - view.x(0f)) / view.scale).coerceIn(keep.left, keep.right) },
        when (side) { Side.Top -> keep.top; Side.Bottom -> keep.bottom; else -> ((finger.y - view.y(0f)) / view.scale).coerceIn(keep.top, keep.bottom) },
    )
    val magnify = view.scale * 7f
    val circle = Path().apply { addOval(Rect(center, radius)) }
    drawCircle(surface, radius + 3.dp.toPx(), center)
    clipPath(circle) {
        withTransform({
            translate(center.x - at.x * magnify, center.y - at.y * magnify)
            scale(magnify * photo.width / image.width, magnify * photo.height / image.height, Offset.Zero)
        }) { drawImage(image, filterQuality = FilterQuality.None) }
        val horizontal = side == Side.Top || side == Side.Bottom
        val arm = if (horizontal) Offset(radius, 0f) else Offset(0f, radius)
        drawLine(accent, center - arm, center + arm, 1.5.dp.toPx())
    }
    drawCircle(accent, radius, center, style = Stroke(2.dp.toPx()))
}
