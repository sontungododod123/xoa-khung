package com.xoakhung.app.ui

import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.xoakhung.app.AppModel
import com.xoakhung.app.PhotoStore
import com.xoakhung.app.SaveMethod
import com.xoakhung.app.SaveState
import com.xoakhung.app.Saver
import com.xoakhung.app.Snippet
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Gửi quá nhiều ảnh một lúc thì hộp chia sẻ của Android không mở được. */
private const val SHARE_LIMIT = 100

/** Lớp phủ khi lưu: từng ảnh rơi mất khung, rồi vòng tiến độ biến thành dấu tích khi xong. */
@Composable
fun SaveOverlay(model: AppModel, runInBackground: () -> Unit, trash: ((Collection<Uri>) -> Unit)?) {
    val state = Saver.state
    var last by remember { mutableStateOf(state) }
    if (state != null) last = state
    AnimatedVisibility(state != null && !Saver.hidden, enter = fadeIn(), exit = fadeOut(tween(260))) {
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
                modifier = Modifier.animateEnterExit(enter = scaleIn(bouncy(), 0.82f) + slideInVertically(bouncy()) { it / 6 }, exit = scaleOut(tween(240, easing = Leave), 0.88f) + slideOutVertically(tween(260, easing = Leave)) { it / 3 }).widthIn(max = 380.dp).fillMaxWidth()
                    .clickable(remember { MutableInteractionSource() }, null) { },
            ) {
                Column(Modifier.verticalScroll(rememberScrollState()).animateContentSize(settle()).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!isShort()) AnimatedContent(
                        when (shown) { is SaveState.Running -> if (shown.total > 3) 0 else 1; is SaveState.Done -> if (shown.saved.isEmpty()) 1 else 2 }, label = "picture",
                        transitionSpec = { (fadeIn(tween(220, 120)) + scaleIn(tween(300, 120), 0.8f)) togetherWith fadeOut(tween(140)) using SizeTransform(clip = false) },
                    ) { scene ->
                        when (scene) {
                            0 -> CutLoop((last as? SaveState.Running)?.latest)
                            1 -> ProgressTick(shown)
                            else -> (last as? SaveState.Done)?.let { Finale(it.saved.map(PhotoStore.Saved::uri).takeLast(3)) }
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    when (shown) {
                        is SaveState.Running -> RunningContent(shown, runInBackground)
                        is SaveState.Done -> DoneContent(shown, model, trash) { share(context, "image/*", shown.saved.map { it.uri }) }
                    }
                }
            }
        }
        if (shown is SaveState.Done && shown.saved.isNotEmpty()) Confetti()
    }
}

@Composable
private fun RunningContent(running: SaveState.Running, runInBackground: () -> Unit) {
    Text("Đang xóa khung", style = MaterialTheme.typography.headlineMedium)
    Spacer(Modifier.height(8.dp))
    RollingText(
        listOfNotNull("${running.done} trên ${running.total} ảnh", remaining(running)).joinToString(", "),
        MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, align = Alignment.CenterHorizontally,
    )
    if (running.total <= 3) return
    Spacer(Modifier.height(18.dp))
    WaveProgress(running.done.toFloat() / running.total, Modifier.fillMaxWidth())
    Spacer(Modifier.height(22.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        SideButton("Dừng", Saver::stop)
        MainButton("Chạy nền", runInBackground)
    }
}

@Composable
private fun RowScope.MainButton(label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Button(onClick, Modifier.weight(1f).pressable(source).heightIn(min = 50.dp), contentPadding = PaddingValues(horizontal = 8.dp), interactionSource = source) { Text(label, textAlign = TextAlign.Center) }
}

@Composable
private fun RowScope.SideButton(label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick, Modifier.weight(1f).pressable(source).heightIn(min = 50.dp), contentPadding = PaddingValues(horizontal = 8.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline), interactionSource = source,
    ) { Text(label, textAlign = TextAlign.Center) }
}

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
    // Con số chạy lên tới tổng số ảnh, cùng nhịp với pháo giấy.
    val counted = remember { Animatable(0f) }
    LaunchedEffect(n) { counted.animateTo(n.toFloat(), tween(if (n > 1) 700 else 0, 160, Arrive)) }
    Text(
        when { n > 0 -> "Đã lưu ${counted.value.roundToInt().coerceAtLeast(1)} ảnh"; done.stopped -> "Đã dừng"; else -> "Chưa lưu được ảnh nào" },
        style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center,
        modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(if (n > 0) "Đã lưu $n ảnh" else if (done.stopped) "Đã dừng" else "Chưa lưu được ảnh nào"); liveRegion = LiveRegionMode.Polite },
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
    Text(lines.joinToString("\n"), Modifier.appear(2), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    Spacer(Modifier.height(22.dp))
    Row(Modifier.appear(4), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (n in 1..SHARE_LIMIT) SideButton("Chia sẻ", share)
        MainButton("Xong", model::finishSaving)
    }
    if (originals.isNotEmpty() && trash != null) {
        TextButton({ trash(originals) }, Modifier.appear(5).padding(top = 8.dp)) {
            Text(if (n == 1) "Chuyển ảnh gốc vào thùng rác" else "Chuyển ${originals.size} ảnh gốc vào thùng rác")
        }
    }
}

@Composable
private fun ProgressTick(state: SaveState) {
    val target = when (state) { is SaveState.Running -> (state.done + 0.4f) / state.total; is SaveState.Done -> 0f }
    val progress = animateFloatAsState(target.coerceIn(0f, 1f), tween(450), label = "progress")
    val accent = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Canvas(Modifier.size(76.dp)) {
        val stroke = 5.dp.toPx()
        val r = size.minDimension / 2 - stroke / 2
        drawCircle(track, r, style = Stroke(stroke))
        drawArc(accent, -90f, 360f * progress.value, false, Offset(stroke / 2, stroke / 2), Size(r * 2, r * 2), style = Stroke(stroke, cap = StrokeCap.Round))
    }
}

/** Màn kết: ba tấm ảnh sạch rơi xuống xòe ra như ảnh vừa in, rồi dấu tích đóng lên. */
@Composable
private fun Finale(photos: List<Uri>) {
    val clock = remember { Animatable(0f) }
    val haptic = LocalHapticFeedback.current
    val images = photos.map { rememberThumbnail(it, 480) }
    val loaded = rememberUpdatedState(images.none { it == null })
    LaunchedEffect(Unit) {
        withTimeoutOrNull(600) { snapshotFlow { loaded.value }.first { it } } // chờ ảnh tải xong để không rơi xuống ba tờ giấy trắng
        clock.animateTo(0.62f, tween(560, easing = LinearEasing))
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        clock.animateTo(1f, tween(380, easing = LinearEasing))
    }
    val paper = MaterialTheme.colorScheme.surface
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    fun phase(from: Float, to: Float) = ((clock.value - from) / (to - from)).coerceIn(0f, 1f)
    Box(Modifier.size(230.dp, 168.dp), contentAlignment = Alignment.Center) {
        photos.forEachIndexed { i, _ ->
            val image = images[i]
            val lean = i - (photos.size - 1) / 2f
            val shape = RoundedCornerShape(12.dp)
            // Thẻ đi theo dáng ảnh, cùng diện tích dù ảnh ngang hay dọc.
            val stretch = sqrt((image?.let { it.width.toFloat() / it.height } ?: 0.8f).coerceIn(0.62f, 1.7f))
            Box(
                Modifier.graphicsLayer {
                    val t = easeOut(phase(i * 0.12f, i * 0.12f + 0.42f))
                    alpha = (t * 2f).coerceIn(0f, 1f)
                    rotationZ = lean * 11f * t + (1 - t) * (if (i % 2 == 0) -24f else 20f)
                    translationX = lean * 46.dp.toPx() * t
                    translationY = -(1 - t) * 190.dp.toPx() + lean * lean * 7.dp.toPx()
                    val s = 1.25f - 0.25f * t
                    scaleX = s; scaleY = s
                }.size(112.dp * stretch, 112.dp / stretch).shadow(6.dp, shape).background(paper, shape).padding(5.dp).clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.surfaceVariant),
            ) { image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) } }
        }
        Canvas(Modifier.align(Alignment.BottomCenter).size(52.dp)) {
            val stamp = easeOut(phase(0.55f, 0.76f))
            if (stamp <= 0f) return@Canvas
            val r = size.minDimension * 0.42f * lerp(1.9f, 1f, stamp)
            val seen = stamp.coerceIn(0f, 1f)
            drawCircle(paper, r * 1.18f, alpha = seen)
            drawCircle(accent, r, alpha = seen)
            drawTick(center, r, phase(0.68f, 0.96f), onAccent)
        }
    }
}

/** Pháo giấy làm từ chính những mảnh khung vừa cắt: bung lên từ giữa rồi lả tả rơi. Diễn một lần, không chặn thao tác. */
@Composable
private fun Confetti() {
    val clock = remember { Animatable(0f) }
    LaunchedEffect(Unit) { clock.animateTo(1f, tween(2100, 330, LinearEasing)) }
    // Mỗi mảnh: hướng, sức bung, độ xoay, bề dài, màu.
    val bits = remember { Random(7).let { r -> List(38) { floatArrayOf(r.nextFloat() * 2 - 1, 0.55f + r.nextFloat() * 0.75f, r.nextFloat() * 900 - 450, 8f + r.nextFloat() * 13f, it.toFloat()) } } }
    Canvas(Modifier.fillMaxSize()) {
        val t = clock.value
        if (t <= 0f || t >= 1f) return@Canvas
        val from = Offset(size.width / 2, size.height * 0.40f)
        val drag = 1f - (1f - t) * (1f - t) * (1f - t)
        for ((side, force, spin, long, index) in bits) {
            val x = from.x + side * size.width * 0.62f * drag
            val y = from.y - force * size.height * 0.34f * drag + size.height * 0.95f * t * t
            val turn = spin * t
            withTransform({ translate(x, y); rotate(turn, Offset.Zero); scale(1f, cos(t * 9f + index), Offset.Zero) }) {
                val w = long.dp.toPx()
                val h = 5.dp.toPx()
                drawRoundRect(FRAME_COLORS[index.toInt() % 4], Offset(-w / 2, -h / 2), Size(w, h), CornerRadius(1.5.dp.toPx()), alpha = ((1f - t) * 3f).coerceAtMost(1f))
            }
        }
    }
}
