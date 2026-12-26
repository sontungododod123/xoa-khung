package com.xoakhung.app.ui

import android.graphics.Bitmap
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SharedTransitionScope.ResizeMode.Companion.scaleToBounds
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import kotlin.coroutines.resume
import kotlin.math.hypot
import kotlinx.coroutines.suspendCancellableCoroutine

/** Lao vào nhanh rồi đáp thật êm: dùng cho mọi thứ đi vào màn hình. */
val Arrive = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1f)
/** Lấy đà rồi vọt đi: dùng cho mọi thứ rời màn hình. */
val Leave = CubicBezierEasing(0.5f, 0f, 0.9f, 0.4f)

fun <T> bouncy() = spring<T>(dampingRatio = 0.6f, stiffness = 420f)
fun <T> settle() = spring<T>(dampingRatio = 0.86f, stiffness = 340f)

/** Nhấn thì lún xuống, nhả thì bật lại. */
@Composable
fun Modifier.pressable(source: InteractionSource, depth: Float = 0.965f): Modifier {
    val down by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (down) depth else 1f, spring(0.5f, 900f), label = "press")
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

/** Trồi lên theo thứ tự [order] khi màn hình vừa mở. [start]: chờ intro xong; [play] = false: đứng yên sẵn. */
@Composable
fun Modifier.appear(order: Int, start: Boolean = true, play: Boolean = true): Modifier {
    val t = remember { Animatable(if (play) 0f else 1f) }
    LaunchedEffect(start) { if (start) t.animateTo(1f, tween(560, order * 60, Arrive)) }
    return graphicsLayer { alpha = (t.value * 1.6f).coerceAtMost(1f); translationY = (1 - t.value) * 34.dp.toPx() }
}

/** Dòng chữ có số: từng chữ số lăn sang giá trị mới, phần chữ thì mờ đổi. Trình đọc màn hình vẫn nghe cả câu. */
@Composable
fun RollingText(text: String, style: TextStyle, modifier: Modifier = Modifier, color: Color = LocalContentColor.current, align: Alignment.Horizontal = Alignment.Start) {
    AnimatedContent(
        text, modifier.clearAndSetSemantics { this.text = AnnotatedString(text) }, label = "sentence",
        contentKey = { it.replace(NUMBER, "#") }, transitionSpec = { fadeIn(tween(240, 60)) togetherWith fadeOut(tween(120)) },
    ) { sentence ->
        val space = with(LocalDensity.current) { (style.fontSize * 0.27f).toDp() }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(space, align)) {
            for (word in sentence.split(' ')) if (word.none(Char::isDigit)) Text(word, style = style, color = color) else Row {
                // Tính vị trí từ hàng đơn vị, để 9 sang 10 chỉ thêm một chữ số ở đầu.
                word.forEachIndexed { i, c -> key(word.length - i) { Digit(c, style, color) } }
            }
        }
    }
}

private val NUMBER = Regex("\\d[\\d.]*")

@Composable
private fun Digit(char: Char, style: TextStyle, color: Color) = AnimatedContent(
    char, label = "digit",
    transitionSpec = {
        val up = if (targetState > initialState) 1 else -1
        (slideInVertically(settle()) { it * up / 2 } + fadeIn(tween(160))) togetherWith (slideOutVertically(tween(160)) { -it * up / 2 } + fadeOut(tween(120))) using SizeTransform(clip = false)
    },
) { Text(it.toString(), style = style, color = color, softWrap = false) }

/** Nút chính của mỗi màn hình. */
@Composable
fun BigButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val source = remember { MutableInteractionSource() }
    Button(onClick, modifier.pressable(source).heightIn(min = 54.dp), enabled, interactionSource = source) {
        RollingText(label, MaterialTheme.typography.labelLarge, align = Alignment.CenterHorizontally)
    }
}

/** Thanh tiến độ gợn sóng. [progress] = null: chưa biết còn bao lâu. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun WaveProgress(progress: Float?, modifier: Modifier = Modifier) {
    if (progress == null) return LinearWavyProgressIndicator(modifier)
    val shown = animateFloatAsState(progress, spring(1f, 90f), label = "progress")
    LinearWavyProgressIndicator({ shown.value }, modifier)
}

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalShared = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalScreenScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * Cùng một tấm ảnh ở hai màn hình thì bay từ chỗ này sang chỗ kia thay vì biến mất rồi hiện lại.
 * [scale]: Fit cho ô ảnh vừa khít, Crop cho khung lớn có khoảng trống quanh ảnh, để hai tấm chồng đúng lên nhau.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedPhoto(uri: Uri, scale: ContentScale = ContentScale.Fit): Modifier {
    val shared = LocalShared.current ?: return this
    val screen = LocalScreenScope.current ?: return this
    return with(shared) {
        this@sharedPhoto.sharedBounds(rememberSharedContentState(uri), screen, boundsTransform = { _, _ -> settle() }, resizeMode = scaleToBounds(scale))
    }
}

/** Đổi sáng tối: chụp lại giao diện cũ rồi khoét rộng dần từ chỗ vừa chạm để lộ giao diện mới. */
class ThemeReveal(private val window: Window) {
    private var old by mutableStateOf<ImageBitmap?>(null)
    private var origin = Offset.Zero
    private var radius by mutableFloatStateOf(0f)

    suspend fun play(at: Offset, change: () -> Unit) {
        val view = window.decorView
        val shot = runCatching { Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888) }.getOrNull()
        val copied = shot != null && suspendCancellableCoroutine { done ->
            runCatching { PixelCopy.request(window, shot, { done.resume(it == PixelCopy.SUCCESS) }, Handler(Looper.getMainLooper())) }.onFailure { done.resume(false) }
        }
        if (!copied) return change()
        origin = at
        radius = 0f
        old = shot.asImageBitmap()
        try {
            change()
            repeat(2) { withFrameNanos { } } // chờ giao diện mới vẽ xong bên dưới
            val far = hypot(maxOf(at.x, view.width - at.x), maxOf(at.y, view.height - at.y))
            Animatable(0f).animateTo(far, tween(620, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f))) { radius = value }
        } finally { old = null }
    }

    @Composable
    fun Layer() {
        val shot = old ?: return
        val hole = remember { Path() }
        Canvas(Modifier.fillMaxSize()) {
            hole.rewind()
            hole.addOval(Rect(origin, radius))
            clipPath(hole, ClipOp.Difference) { drawImage(shot) }
        }
    }
}

val LocalThemeReveal = staticCompositionLocalOf<ThemeReveal?> { null }

