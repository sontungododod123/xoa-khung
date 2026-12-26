package com.xoakhung.app.ui

import android.animation.ValueAnimator
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.LifecycleResumeEffect
import java.util.Calendar

/** Buổi trong ngày: lời chào và màu của phong cảnh minh họa đi theo nhau. */
enum class Daytime(val greeting: String, val skyTop: Color, val skyLow: Color, val orb: Color, val far: Color, val mid: Color, val near: Color) {
    Morning("Chào buổi sáng", Color(0xFFEBC4A6), Color(0xFFF6E3CF), Color(0xFFD9734E), Color(0xFFB9BFA6), Color(0xFF7F907A), Color(0xFF3D4F45)),
    Noon("Chào buổi trưa", Color(0xFFA5C6CC), Color(0xFFE9EDDD), Color(0xFFF0B95A), Color(0xFFABC09B), Color(0xFF6E8F72), Color(0xFF345443)),
    Afternoon("Chào buổi chiều", Color(0xFFDE8E68), Color(0xFFF7D6AB), Color(0xFFC74A2B), Color(0xFFC7A488), Color(0xFF8B735E), Color(0xFF483E37)),
    Night("Chào buổi tối", Color(0xFF1E2540), Color(0xFF655F82), Color(0xFFF4E8CB), Color(0xFF59627E), Color(0xFF39435F), Color(0xFF1D2437));

    companion object {
        fun now() = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
            in 4..10 -> Morning; in 11..13 -> Noon; in 14..17 -> Afternoon; else -> Night
        }
    }
}

private val STARS = floatArrayOf(0.10f, 0.14f, 0.22f, 0.30f, 0.34f, 0.10f, 0.46f, 0.24f, 0.55f, 0.08f, 0.50f, 0.40f, 0.84f, 0.12f, 0.91f, 0.30f, 0.16f, 0.44f)

/** [rise]: 0 mặt trời còn dưới chân đồi, 1 đã lên hết. [tilt]: máy nghiêng, lớp gần trôi nhiều hơn lớp xa. */
fun DrawScope.drawLandscape(x: Float, y: Float, w: Float, h: Float, time: Daytime, rise: Float = 1f, tilt: Offset = Offset.Zero) {
    drawRect(Brush.verticalGradient(listOf(time.skyTop, time.skyLow), y, y + h * 0.75f), Offset(x, y), Size(w, h))
    if (time == Daytime.Night) for (i in STARS.indices step 2) {
        drawCircle(time.orb.copy(alpha = (0.35f + i % 3 * 0.2f) * rise.coerceIn(0f, 1f)), h * (0.006f + i % 4 * 0.002f), Offset(x + w * STARS[i] - tilt.x * w * 0.01f, y + h * STARS[i + 1]))
    }
    val orb = Offset(x + w * (0.70f - tilt.x * 0.03f), y + h * (lerp(0.86f, 0.36f, rise) + tilt.y * 0.03f))
    drawCircle(Brush.radialGradient(listOf(time.orb.copy(alpha = 0.34f), time.orb.copy(alpha = 0f)), orb, h * 0.30f), h * 0.30f, orb)
    drawCircle(time.orb, h * 0.13f, orb)
    if (time == Daytime.Night) {
        val crater = time.skyLow.copy(alpha = 0.22f)
        drawCircle(crater, h * 0.028f, orb + Offset(-h * 0.04f, -h * 0.03f)); drawCircle(crater, h * 0.018f, orb + Offset(h * 0.045f, h * 0.01f)); drawCircle(crater, h * 0.022f, orb + Offset(-h * 0.01f, h * 0.06f))
    }
    fun hill(color: Color, depth: Float, vararg p: Float) = drawPath(Path().apply {
        // Vẽ dư hai bên để khi trôi theo độ nghiêng không hở mép.
        val dx = x - tilt.x * w * depth
        val dy = y + (1 - rise) * h * depth * 3 + tilt.y * h * depth
        val spare = w * 0.12f
        moveTo(dx - spare, y + h * 1.2f)
        lineTo(dx - spare, dy + h * p[0]); lineTo(dx, dy + h * p[0])
        for (i in 1 until p.size step 4) quadraticTo(dx + w * p[i], dy + h * p[i + 1], dx + w * p[i + 2], dy + h * p[i + 3])
        lineTo(dx + w + spare, dy + h * p[p.size - 1]); lineTo(dx + w + spare, y + h * 1.2f)
        close()
    }, color)
    hill(time.far, 0.04f, 0.60f, 0.18f, 0.38f, 0.40f, 0.56f, 0.70f, 0.78f, 1f, 0.50f)
    hill(time.mid, 0.08f, 0.78f, 0.25f, 0.56f, 0.52f, 0.72f, 0.78f, 0.86f, 1f, 0.66f)
    hill(time.near, 0.13f, 0.92f, 0.30f, 0.76f, 0.58f, 0.88f, 0.80f, 0.98f, 1f, 0.84f)
}

/** Độ nghiêng của máy so với tư thế đang cầm; đứng yên nếu người dùng đã tắt hiệu ứng động. */
@Composable
private fun rememberTilt(): State<Offset> {
    val context = LocalContext.current
    val tilt = remember { mutableStateOf(Offset.Zero) }
    LifecycleResumeEffect(Unit) {
        val manager = context.getSystemService(SensorManager::class.java)
        val listener = object : SensorEventListener {
            private var rest: Offset? = null
            override fun onSensorChanged(e: SensorEvent) {
                val now = Offset(e.values[0], e.values[1]) / SensorManager.GRAVITY_EARTH
                val from = rest ?: now
                rest = from + (now - from) * 0.02f // cầm kiểu khác một lúc thì đó là tư thế cân bằng mới
                val lean = (now - from) * 2.2f
                val step = (Offset(lean.x.coerceIn(-1f, 1f), lean.y.coerceIn(-1f, 1f)) - tilt.value) * 0.14f
                if (step.getDistanceSquared() > 4e-6f) tilt.value += step // máy nằm yên thì không vẽ lại
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        if (ValueAnimator.areAnimatorsEnabled()) manager.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let { manager.registerListener(listener, it, SensorManager.SENSOR_DELAY_GAME) }
        onPauseOrDispose { manager.unregisterListener(listener) }
    }
    return tilt
}

/** Tấm ảnh nhỏ bị cắt rời dải khung. Chạy khi [start], chạm vào để xem lại. */
@Composable
fun CutIllustration(modifier: Modifier, start: Boolean = true, time: Daytime = remember { Daytime.now() }) {
    var plays by rememberSaveable { mutableIntStateOf(0) }
    val clock = remember { Animatable(0f) }
    val haptic = LocalHapticFeedback.current
    val tilt by rememberTilt()
    LaunchedEffect(plays, start) {
        if (!start) return@LaunchedEffect
        clock.snapTo(0f)
        clock.animateTo(0.42f, tween(1180, 120, LinearEasing))
        if (plays > 0) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
        clock.animateTo(1f, tween(1500, easing = LinearEasing))
    }
    val accent = MaterialTheme.colorScheme.primary
    val frame = MaterialTheme.colorScheme.surface
    val line = MaterialTheme.colorScheme.outline
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(
        modifier
            .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = "Xem lại") { plays++ }
            .semantics { contentDescription = "Hình minh họa: dải khung watermark bị cắt rời khỏi tấm ảnh" },
    ) {
        val t = clock.value
        fun phase(from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)
        val scan = easeInOut(phase(0.10f, 0.40f))
        val fall = easeOut(phase(0.42f, 0.86f))
        val rise = if (plays > 0) 1f else easeOut(phase(0f, 0.36f))

        val w = size.width * 0.80f
        val photoH = w * 0.62f
        val barH = w * 0.15f
        val left = (size.width - w) / 2
        val top = lerp(size.height * 0.5f - (photoH + barH) / 2, size.height * 0.03f, easeInOut(phase(0.42f, 0.8f)))
        val radius = w * 0.035f
        // Cắt xong tấm ảnh nảy nhẹ lên vì hết bị dải khung kéo xuống.
        val kick = phase(0.42f, 0.50f) - phase(0.50f, 0.66f)
        val sway = -tilt.x * 2.2f

        withTransform({ rotate(sway * fall.coerceIn(0f, 1f), Offset(size.width / 2, size.height / 2)) }) {
            val barRect = Rect(left, top + photoH, left + w, top + photoH + barH)
            withTransform({
                translate(left = w * 0.02f * fall + tilt.x * w * -0.03f * fall, top = barH * 0.85f * fall)
                rotate((6.5f + tilt.x * -3f) * fall, Offset(left, barRect.top))
            }) { drawBar(barRect, radius, fall, frame, line, ink) }

            val lift = -kick * size.height * 0.012f
            val photo = Path().apply {
                val r = CornerRadius(radius)
                val b = CornerRadius(radius * 0.4f * fall)
                addRoundRect(RoundRect(Rect(left, top + lift, left + w, top + lift + photoH), r, r, b, b))
            }
            clipPath(photo) { drawLandscape(left, top + lift, w, photoH, time, rise, tilt) }
        }

        // Đường quét đi xuống rồi dừng đúng ranh giới, sau đó mờ đi khi dải khung rời ra.
        val scanAlpha = (phase(0.08f, 0.14f) - phase(0.44f, 0.56f)).coerceIn(0f, 1f)
        if (scanAlpha > 0f) {
            val y = lerp(top, top + photoH, scan)
            drawRect(
                Brush.verticalGradient(listOf(accent.copy(alpha = 0f), accent.copy(alpha = 0.28f * scanAlpha)), startY = y - photoH * 0.22f, endY = y),
                Offset(left, maxOf(top, y - photoH * 0.22f)), Size(w, minOf(photoH * 0.22f, y - top)),
            )
            drawLine(accent.copy(alpha = scanAlpha), Offset(left - w * 0.05f, y), Offset(left + w * 1.05f, y), 2.5.dp.toPx())
        }
    }
}

fun easeInOut(x: Float) = if (x < 0.5f) 4 * x * x * x else 1 - (-2 * x + 2).let { it * it * it } / 2

/** Rơi rồi nảy nhẹ một nhịp trước khi nằm yên. */
fun easeOut(x: Float): Float {
    val c = 1.4f
    val p = x - 1
    return 1 + (c + 1) * p * p * p + c * p * p
}

private fun DrawScope.drawBar(r: Rect, radius: Float, detached: Float, fill: Color, line: Color, ink: Color) {
    val bottom = CornerRadius(radius)
    val topCorner = CornerRadius(radius * 0.4f * detached.coerceIn(0f, 1f))
    val shape = Path().apply { addRoundRect(RoundRect(r, topCorner, topCorner, bottom, bottom)) }
    drawPath(shape, fill)
    drawPath(shape, line, style = Stroke(1.dp.toPx()))
    fun strip(x: Float, y: Float, width: Float, height: Float, alpha: Float) = drawRoundRect(
        ink.copy(alpha = alpha), Offset(r.left + r.width * x, r.top + r.height * y), Size(r.width * width, r.height * height), CornerRadius(r.height),
    )
    strip(0.05f, 0.30f, 0.27f, 0.17f, 0.85f)
    strip(0.05f, 0.60f, 0.17f, 0.10f, 0.35f)
    FRAME_COLORS.forEachIndexed { i, c -> drawCircle(if (ink.luminance() > 0.5f) lerp(c, ink, 0.18f) else c, r.height * 0.12f, Offset(r.left + r.width * (0.72f + i * 0.065f), r.top + r.height * 0.38f)) }
    strip(0.70f, 0.64f, 0.24f, 0.10f, 0.35f)
}

/** Bốn chấm màu trên dải khung; pháo giấy lúc lưu xong cũng dùng bộ màu này. */
val FRAME_COLORS = listOf(Color(0xFFE9B99F), Color(0xFFC6613F), Color(0xFF8C9A84), Color(0xFF3D4F45))
