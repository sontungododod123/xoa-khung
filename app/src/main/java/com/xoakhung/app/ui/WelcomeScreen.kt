package com.xoakhung.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import kotlin.math.absoluteValue
import kotlinx.coroutines.launch

private class Page(val title: String, val detail: String, val picture: @Composable (Modifier, Boolean) -> Unit)

private val PAGES = listOf(
    Page("Trả lại đúng tấm ảnh gốc", "App tự tìm dải khung mà máy ảnh gắn thêm, rồi cắt đúng tới từng pixel.") { m, on -> CutIllustration(m, start = on) },
    Page("Quét một lần, sạch cả máy", "Tìm mọi ảnh còn khung trong thư viện và xóa một lượt. Bạn cứ dùng máy bình thường trong lúc chờ.") { m, on ->
        Box(m, contentAlignment = Alignment.Center) { Searching(running = on) }
    },
    Page("Ảnh của bạn vẫn là của bạn", "Mọi thứ chạy ngay trên máy, không gửi ảnh đi đâu. Bản gốc còn nguyên, ảnh sạch giữ đủ chất lượng.") { m, on -> KeepIllustration(m, on) },
)

/** Giới thiệu ba trang cho lần mở đầu tiên. Bỏ qua được bất cứ lúc nào, xem lại trong Cài đặt. */
@Composable
fun WelcomeScreen(start: Boolean, onDone: () -> Unit) {
    val pager = rememberPagerState { PAGES.size }
    val scope = rememberCoroutineScope()
    val last = pager.targetPage == PAGES.lastIndex
    BackHandler { if (pager.currentPage > 0) scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } else onDone() }
    Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        TextButton(onDone, Modifier.align(Alignment.End).padding(8.dp).appear(4, start)) { Text("Bỏ qua") }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { index ->
            val page = PAGES[index]
            // Lật trang: hình trôi chậm hơn chữ nên trông có chiều sâu.
            val picture: @Composable (Modifier) -> Unit = { modifier ->
                Box(modifier.graphicsLayer {
                    val off = pager.offset(index)
                    translationX = off * size.width * 0.45f
                    val s = 1f - off.absoluteValue * 0.18f
                    scaleX = s; scaleY = s; alpha = (1f - off.absoluteValue).coerceIn(0f, 1f)
                }, contentAlignment = Alignment.Center) {
                    page.picture(Modifier.widthIn(max = 380.dp).aspectRatio(1.22f).appear(0, start), start && pager.settledPage == index)
                }
            }
            val words: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 28.dp), verticalArrangement = Arrangement.Center) {
                    Text(page.title, Modifier.appear(1, start), style = MaterialTheme.typography.displaySmall)
                    Spacer(Modifier.height(10.dp))
                    Text(page.detail, Modifier.appear(2, start).widthIn(max = 460.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (isShort()) Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                picture(Modifier.weight(1f).fillMaxHeight()); words(Modifier.weight(1f))
            } else Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                picture(Modifier.weight(1.2f).fillMaxWidth()); words(Modifier.weight(1f).widthIn(max = 520.dp).fillMaxWidth())
            }
        }
        Row(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(start = 28.dp, end = 20.dp, top = 8.dp, bottom = 16.dp).appear(3, start),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Dots(pager)
            BigButton(if (last) "Bắt đầu" else "Tiếp tục", { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, Modifier.widthIn(min = 148.dp))
        }
    }
}

/** Trang [index] đang lệch khỏi giữa màn hình bao nhiêu trang. */
private fun PagerState.offset(index: Int) = currentPage - index + currentPageOffsetFraction

@Composable
private fun Dots(pager: PagerState) {
    val on = MaterialTheme.colorScheme.primary
    val off = MaterialTheme.colorScheme.outline
    Canvas(Modifier.size(76.dp, 8.dp).semantics { contentDescription = "Trang ${pager.currentPage + 1} trên ${pager.pageCount}" }) {
        var x = 0f
        repeat(pager.pageCount) { i ->
            val near = (1f - pager.offset(i).absoluteValue).coerceIn(0f, 1f)
            val w = lerp(size.height, size.height * 3.6f, near)
            drawRoundRect(lerp(off, on, near), Offset(x, 0f), Size(w, size.height), CornerRadius(size.height / 2))
            x += w + size.height
        }
    }
}

/** Một chồng ảnh tách thành hai bản, bản gốc và bản sạch, rồi dấu tích đóng xuống. */
@Composable
private fun KeepIllustration(modifier: Modifier, start: Boolean) {
    val clock = remember { Animatable(0f) }
    val time = remember { Daytime.now() }
    LaunchedEffect(start) { if (start) clock.animateTo(1f, tween(1500, 80, LinearEasing)) else clock.snapTo(0f) }
    val paper = MaterialTheme.colorScheme.surface
    val line = MaterialTheme.colorScheme.outline
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val ink = MaterialTheme.colorScheme.onSurface
    Canvas(modifier.semantics { contentDescription = "Hình minh họa: bản gốc và bản đã xóa khung nằm cạnh nhau" }) {
        fun phase(from: Float, to: Float) = ((clock.value - from) / (to - from)).coerceIn(0f, 1f)
        val part = easeOut(phase(0.05f, 0.5f))
        val w = size.width * 0.52f
        val h = w * 0.74f
        val mid = Offset(size.width / 2, size.height / 2)
        fun print(shift: Offset, tilt: Float, framed: Boolean) = withTransform({ translate(mid.x + shift.x, mid.y + shift.y); rotate(tilt, Offset.Zero) }) {
            val border = w * 0.035f
            val foot = if (framed) h * 0.20f else border
            val box = Rect(-w / 2, -h / 2, w / 2, h / 2)
            drawRoundRect(line, box.topLeft - Offset(1f, 1f), Size(w + 2f, h + 2f), CornerRadius(w * 0.05f))
            drawRoundRect(paper, box.topLeft, box.size, CornerRadius(w * 0.05f))
            val inner = Rect(box.left + border, box.top + border, box.right - border, box.bottom - foot)
            clipPath(Path().apply { addRoundRect(RoundRect(inner, CornerRadius(w * 0.03f))) }) { drawLandscape(inner.left, inner.top, inner.width, inner.height, time) }
            if (framed) {
                drawRoundRect(ink.copy(alpha = 0.8f), Offset(inner.left, box.bottom - foot * 0.62f), Size(w * 0.26f, foot * 0.24f), CornerRadius(foot))
                FRAME_COLORS.forEachIndexed { i, c -> drawCircle(c, foot * 0.14f, Offset(inner.right - w * 0.045f * (3 - i) - foot * 0.14f, box.bottom - foot * 0.5f)) }
            }
        }
        print(Offset(-w * 0.36f * part, -h * 0.20f * part), -7f * part, framed = true)
        print(Offset(w * 0.34f * part, h * 0.24f * part), 5f * part, framed = false)
        val stamp = easeOut(phase(0.52f, 0.78f))
        if (stamp > 0f) {
            val at = mid + Offset(w * 0.80f, h * 0.66f)
            val r = w * 0.13f * lerp(1.7f, 1f, stamp)
            drawCircle(paper, r * 1.18f, at, stamp.coerceIn(0f, 1f)); drawCircle(accent, r, at, stamp.coerceIn(0f, 1f))
            drawTick(at, r, phase(0.66f, 0.92f), onAccent)
        }
    }
}

/** Dấu tích được viết ra dần theo [progress] trong vòng tròn bán kính [r]. */
fun DrawScope.drawTick(center: Offset, r: Float, progress: Float, color: Color) {
    if (progress <= 0f) return
    val path = Path().apply { moveTo(center.x - r * 0.40f, center.y + r * 0.04f); lineTo(center.x - r * 0.10f, center.y + r * 0.32f); lineTo(center.x + r * 0.42f, center.y - r * 0.26f) }
    val measure = PathMeasure().apply { setPath(path, false) }
    val drawn = Path()
    measure.getSegment(0f, measure.length * progress, drawn)
    drawPath(drawn, color, style = Stroke(r * 0.14f, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
