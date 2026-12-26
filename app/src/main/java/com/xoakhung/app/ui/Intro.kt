package com.xoakhung.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.xoakhung.app.R

private const val CUT = 780f
private const val OPEN = 940f
private const val END = 1560f

/**
 * Mở app: khung hình đầu trùng khít màn hình khởi động của hệ thống, dải khung ghép vào ảnh, đường quét chạy qua,
 * rồi vết cắt xẻ đôi cả màn hình để lộ trang chủ. Chạm vào thì bỏ qua. [onShown]: khung hình đầu đã lên màn hình.
 * [onOpen]: trang chủ bắt đầu lộ ra.
 */
@Composable
fun Intro(onShown: () -> Unit, onOpen: () -> Unit, onEnd: () -> Unit) {
    val clock = remember { Animatable(0f) } // mili giây
    var skipped by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(skipped) {
        if (clock.value == 0f) {
            repeat(2) { withFrameNanos { } }
            onShown()
            repeat(2) { withFrameNanos { } }
        }
        suspend fun runTo(time: Float) = clock.animateTo(time, tween((time - clock.value).toInt().coerceAtLeast(0), easing = LinearEasing))
        if (skipped) { if (clock.value < OPEN) clock.snapTo(OPEN) } else {
            runTo(CUT)
            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
            runTo(OPEN)
        }
        onOpen()
        runTo(END)
        onEnd()
    }
    val back = colorResource(R.color.accent)
    val name = rememberTextMeasurer().measure("Xóa Khung", MaterialTheme.typography.displaySmall.copy(color = CREAM))
    // Cùng nét vẽ với ic_foreground.xml, để nối liền với biểu tượng trên màn hình khởi động.
    val print = remember { path("M36,29 H72 A4,4 0 0 1 76,33 V61 H32 V33 A4,4 0 0 1 36,29 Z") }
    val hill = remember { path("M32,61 V55 L44,43 L55,54 L61,49 L76,61 Z") }
    val bar = remember { path("M33,66 H77 V74 A4,4 0 0 1 73,78 H37 A4,4 0 0 1 33,74 Z") }
    Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }.pointerInput(Unit) { detectTapGestures(onPress = { skipped = true }) }) {
        val now = clock.value
        fun phase(from: Float, to: Float) = ((now - from) / (to - from)).coerceIn(0f, 1f)
        val k = 288.dp.toPx() / 108f
        val origin = Offset(size.width / 2 - 54 * k, size.height / 2 - 54 * k)
        val cut = origin.y + 61 * k
        val open = Leave.transform(phase(OPEN, END))

        fun DrawScope.art(draw: DrawScope.() -> Unit) = withTransform({ translate(origin.x, origin.y); scale(k, k, Offset.Zero) }, draw)
        val attach = easeOut(phase(130f, 430f))
        val fall = phase(CUT, OPEN + 260f)

        // Nửa dưới rơi xuống và nghiêng đi, y như dải khung của tấm ảnh.
        withTransform({ translate(0f, (size.height - cut) * 1.35f * open); rotate(9f * open, Offset(0f, cut)) }) {
            drawRect(back, Offset(-size.width * 0.3f, cut), Size(size.width * 1.6f, size.height * 1.2f))
            art {
                withTransform({
                    translate(lerp(0f, -1f, attach) + 2f * fall, lerp(0f, -5f, attach) + 30f * fall * fall)
                    rotate(lerp(11f, 0f, attach) + 16f * fall, Offset(32f, 70f))
                }) {
                    val fade = 1f - phase(CUT + 90f, OPEN + 200f)
                    drawPath(bar, CREAM, fade)
                    drawRect(back, Offset(38f, 70.5f), Size(16f, 3f), fade)
                    drawCircle(back, 1.7f, Offset(65.2f, 72f), fade); drawCircle(back, 1.7f, Offset(70.2f, 72f), fade)
                }
            }
            val shown = Arrive.transform(phase(260f, 700f))
            drawText(name, topLeft = Offset((size.width - name.size.width) / 2f, origin.y + (93f + 6f * (1 - shown)) * k), alpha = shown)
        }
        // Nửa trên kéo tấm ảnh đi lên.
        withTransform({ translate(0f, -cut * 1.05f * open) }) {
            drawRect(back, Offset.Zero, Size(size.width, cut + 1f))
            art {
                val kick = 1f * (phase(CUT, CUT + 60f) - phase(CUT + 60f, OPEN + 60f))
                translate(0f, -kick) { drawPath(print, CREAM); drawCircle(Color(0xFFE9B99F), 5f, Offset(64f, 40f)); drawPath(hill, Color(0xFF3D4F45)) }
            }
        }
        val scan = easeInOut(phase(430f, CUT))
        val glow = phase(430f, 500f) - phase(CUT, CUT + 120f)
        if (glow > 0f) {
            // Tới đúng ranh giới thì đường quét vươn ra hết bề ngang: đó là chỗ màn hình sắp bị cắt.
            val y = lerp(origin.y + 27 * k, cut, scan)
            val reach = lerp(26f * k, size.width, easeInOut(phase(CUT - 110f, CUT + 40f)))
            fun line(color: Color, half: Float) = drawLine(color.copy(alpha = glow), Offset(size.width / 2 - half, y), Offset(size.width / 2 + half, y), 2.5.dp.toPx())
            line(CREAM, reach)
            line(back, 22f * k) // tấm ảnh cũng màu kem, nên đoạn đè lên ảnh phải đổi màu mới thấy
        }
    }
}

private val CREAM = Color(0xFFFAF9F5)
private fun path(data: String): Path = PathParser().parsePathString(data).toPath()
private fun DrawScope.translate(x: Float, y: Float, draw: DrawScope.() -> Unit) = withTransform({ translate(x, y) }, draw)
