package com.xoakhung.app.ui

import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.xoakhung.app.AppModel
import com.xoakhung.app.SaveMethod
import com.xoakhung.app.SaveState
import com.xoakhung.app.Saver
import com.xoakhung.app.Snippet
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/** Gửi quá nhiều ảnh một lúc thì hộp chia sẻ của Android không mở được. */
private const val SHARE_LIMIT = 100

/** Lớp phủ khi lưu: từng ảnh rơi mất khung, rồi vòng tiến độ biến thành dấu tích khi xong. */
@Composable
fun SaveOverlay(model: AppModel, runInBackground: () -> Unit, trash: ((Collection<Uri>) -> Unit)?) {
    val state = Saver.state
    var last by remember { mutableStateOf(state) }
    if (state != null) last = state
    AnimatedVisibility(state != null && !Saver.hidden, enter = fadeIn(), exit = fadeOut()) {
        val shown = last ?: return@AnimatedVisibility
        val context = LocalContext.current
        BackHandler { if (shown is SaveState.Done) model.finishSaving() }
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                .clickable(remember { MutableInteractionSource() }, null) { if (shown is SaveState.Done) model.finishSaving() }
                .safeDrawingPadding().padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(32.dp), color = MaterialTheme.colorScheme.background,
                modifier = Modifier.animateEnterExit(enter = scaleIn(spring(0.75f, 400f), 0.9f)).widthIn(max = 380.dp).fillMaxWidth()
                    .clickable(remember { MutableInteractionSource() }, null) { },
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()).animateContentSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!isShort()) AnimatedContent(
                        shown is SaveState.Running && shown.total > 3, label = "picture",
                        transitionSpec = { (fadeIn(tween(220, 120)) + scaleIn(tween(300, 120), 0.8f)) togetherWith fadeOut(tween(140)) },
                    ) { many -> if (many) CutLoop((last as? SaveState.Running)?.latest) else ProgressTick(shown) }
                    Spacer(Modifier.height(18.dp))
                    when (shown) {
                        is SaveState.Running -> RunningContent(shown, runInBackground)
                        is SaveState.Done -> DoneContent(shown, model, trash) { share(context, "image/*", shown.saved.map { it.uri }) }
                    }
                }
            }
        }
    }
}

@Composable
private fun RunningContent(running: SaveState.Running, runInBackground: () -> Unit) {
    Text("Đang xóa khung", style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(8.dp))
    Text(
        listOfNotNull("${running.done} trên ${running.total} ảnh", remaining(running)).joinToString(", "),
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
    )
    if (running.total <= 3) return
    Spacer(Modifier.height(18.dp))
    val progress by animateFloatAsState(running.done.toFloat() / running.total, label = "progress")
    LinearProgressIndicator({ progress }, Modifier.fillMaxWidth().height(8.dp), drawStopIndicator = {})
    Spacer(Modifier.height(22.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SideButton("Dừng", Saver::stop)
        MainButton("Chạy nền", runInBackground)
    }
}

@Composable
private fun RowScope.MainButton(label: String, onClick: () -> Unit) =
    Button(onClick, Modifier.weight(1f).heightIn(min = 50.dp), contentPadding = PaddingValues(horizontal = 8.dp)) { Text(label, textAlign = TextAlign.Center) }

@Composable
private fun RowScope.SideButton(label: String, onClick: () -> Unit) = OutlinedButton(
    onClick, Modifier.weight(1f).heightIn(min = 50.dp), contentPadding = PaddingValues(horizontal = 8.dp), border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
) { Text(label, textAlign = TextAlign.Center) }

/** Ước lượng thời gian còn lại, chỉ nói khi đã đo đủ vài ảnh. */
fun remaining(running: SaveState.Running): String? {
    if (running.done < 5) return null
    val seconds = (SystemClock.elapsedRealtime() - running.startedAt) / 1000.0 / running.done * (running.total - running.done)
    return if (seconds < 50) "còn chưa tới 1 phút" else "còn khoảng ${(seconds / 60).roundToInt().coerceAtLeast(1)} phút"
}

/** Ảnh vừa xử lý: khung rời ra và rơi xuống. */
@Composable
private fun CutLoop(latest: Snippet?) {
    val fall = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(latest) }
    val newest by rememberUpdatedState(latest)
    LaunchedEffect(Unit) {
        // Ảnh tới nhanh hơn hiệu ứng thì bỏ bớt, để mỗi lần cắt luôn chạy trọn vẹn.
        while (true) {
            fall.animateTo(1f, tween(620, delayMillis = 160, easing = FastOutSlowInEasing))
            shown = snapshotFlow { newest }.first { it != null && it !== shown }
            fall.snapTo(0f)
        }
    }
    val image = remember(shown) { shown?.image?.asImageBitmap() }
    val empty = MaterialTheme.colorScheme.surfaceVariant
    Canvas(Modifier.size(220.dp, 168.dp)) {
        val s = shown
        if (s == null || image == null) {
            drawRoundRect(empty, Offset(size.width * 0.18f, 0f), Size(size.width * 0.64f, size.height), CornerRadius(12.dp.toPx()))
            return@Canvas
        }
        val scale = min(size.width / s.width, size.height / s.height)
        val left = (size.width - s.width * scale) / 2
        val top = (size.height - s.height * scale) / 2
        val i = s.insets
        val t = fall.value
        fun part(l: Int, u: Int, r: Int, b: Int, shift: Offset, tilt: Float, alpha: Float) {
            if (r <= l || b <= u || alpha <= 0f) return
            withTransform({
                translate(left + shift.x, top + shift.y)
                rotate(tilt, Offset(l * scale, u * scale))
                clipRect(l * scale, u * scale, r * scale, b * scale)
                scale(s.width * scale / image.width, s.height * scale / image.height, Offset.Zero)
            }) { drawImage(image, alpha = alpha, filterQuality = FilterQuality.Medium) }
        }
        // Mờ hẳn trước khi mảnh khung rơi tới dòng chữ bên dưới.
        val gone = (1f - t * 1.5f).coerceIn(0f, 1f)
        val far = 34.dp.toPx() * t * t
        part(0, 0, s.width, i.top, Offset(0f, -far), 0f, gone)
        part(0, i.top, i.left, s.height - i.bottom, Offset(-far, 0f), 0f, gone)
        part(s.width - i.right, i.top, s.width, s.height - i.bottom, Offset(far, 0f), 0f, gone)
        part(0, s.height - i.bottom, s.width, s.height, Offset(0f, far * 1.3f), 8f * t, gone)
        part(i.left, i.top, s.width - i.right, s.height - i.bottom, Offset.Zero, 0f, 1f)
    }
}

@Composable
private fun DoneContent(done: SaveState.Done, model: AppModel, trash: ((Collection<Uri>) -> Unit)?, share: () -> Unit) {
    val n = done.saved.size
    Text(
        when { n > 0 -> "Đã lưu $n ảnh"; done.stopped -> "Đã dừng"; else -> "Chưa lưu được ảnh nào" },
        style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
    )
    Spacer(Modifier.height(8.dp))
    val originals = model.originals(done)
    val lossy = done.saved.count { it.lossy }
    val lines = buildList {
        val cleared = originals.isEmpty() && done.saved.any { it.original != null && !it.lossy }
        if (n > 0) add("Ảnh ở album XoaKhung" + if (cleared) "." else ", bản gốc còn nguyên.")
        val packed = done.saved.count { it.method == SaveMethod.Jpeg }
        if (n > 0) add(when {
            packed == n -> "Ảnh được nén JPEG ở mức nét nhất."
            packed > 0 -> "$packed ảnh được nén JPEG ở mức nét nhất, còn lại giữ nguyên chất lượng."
            done.saved.any { it.hdr } -> "Không nén lại, giữ đủ chất lượng và HDR."
            else -> "Không nén lại, chất lượng giữ nguyên."
        })
        if (lossy > 0) add("$lossy ảnh mất HDR hoặc video đi kèm, bạn nên giữ bản gốc.")
        if (done.stopped) add("Phần còn lại chạy tiếp lúc nào cũng được.")
        if (done.failed > 0) add("${done.failed} ảnh chưa lưu được. Kiểm tra dung lượng máy rồi lưu lại.")
    }
    Text(lines.joinToString("\n"), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    Spacer(Modifier.height(22.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (n in 1..SHARE_LIMIT) SideButton("Chia sẻ", share)
        MainButton("Xong", model::finishSaving)
    }
    if (originals.isNotEmpty() && trash != null) {
        TextButton({ trash(originals) }, Modifier.padding(top = 8.dp)) {
            Text(if (n == 1) "Chuyển ảnh gốc vào thùng rác" else "Chuyển ${originals.size} ảnh gốc vào thùng rác")
        }
    }
}

@Composable
private fun ProgressTick(state: SaveState) {
    val target = when (state) { is SaveState.Running -> (state.done + 0.4f) / state.total; is SaveState.Done -> 1f }
    val progress by animateFloatAsState(target.coerceIn(0f, 1f), tween(450), label = "progress")
    val tick = remember { Animatable(0f) }
    val done = state is SaveState.Done && state.saved.isNotEmpty()
    LaunchedEffect(done) { if (done) tick.animateTo(1f, tween(420, delayMillis = 280)) }
    val accent = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    val onAccent = MaterialTheme.colorScheme.onPrimary
    Canvas(Modifier.size(76.dp)) {
        val stroke = 5.dp.toPx()
        val r = size.minDimension / 2 - stroke / 2
        drawCircle(track, r, style = Stroke(stroke))
        drawArc(accent, -90f, 360f * progress, false, Offset(stroke / 2, stroke / 2), Size(r * 2, r * 2), style = Stroke(stroke, cap = StrokeCap.Round))
        if (tick.value > 0f) {
            drawCircle(accent, (r + stroke / 2) * (tick.value * 2f).coerceAtMost(1f))
            val path = Path().apply {
                moveTo(size.width * 0.31f, size.height * 0.52f)
                lineTo(size.width * 0.45f, size.height * 0.65f)
                lineTo(size.width * 0.70f, size.height * 0.38f)
            }
            val measure = PathMeasure().apply { setPath(path, false) }
            val part = Path()
            measure.getSegment(0f, measure.length * ((tick.value - 0.3f) / 0.7f).coerceIn(0f, 1f), part)
            drawPath(part, onAccent, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}
