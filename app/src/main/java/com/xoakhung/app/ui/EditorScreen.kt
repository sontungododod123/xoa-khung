package com.xoakhung.app.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.xoakhung.app.AppModel
import com.xoakhung.app.Photo
import com.xoakhung.app.PhotoItem
import com.xoakhung.app.SaveMethod
import com.xoakhung.app.Saver
import com.xoakhung.app.core.Insets
import com.xoakhung.app.core.Side
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
fun EditorScreen(model: AppModel, addMore: () -> Unit) {
    // Khi rời màn hình danh sách đã rỗng nhưng hiệu ứng chuyển cảnh còn chạy.
    if (model.items.isEmpty()) return
    var adjusting by rememberSaveable { mutableStateOf(false) }
    var showOriginal by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(Side.Bottom) }
    var confirmExit by remember { mutableStateOf(false) }

    val pager = rememberPagerState(model.current) { model.items.size }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.collect { model.current = it } }
    LaunchedEffect(model.current, model.items.size) {
        val target = model.current.coerceIn(0, (model.items.size - 1).coerceAtLeast(0))
        if (pager.settledPage != target || pager.currentPage != target) pager.animateScrollToPage(target)
    }
    val item = model.items[pager.currentPage.coerceIn(0, model.items.lastIndex)]
    LaunchedEffect(item) {
        showOriginal = false
        selected = Side.entries.maxBy { item.insets[it] }.takeIf { item.insets[it] > 0 } ?: Side.Bottom
    }

    fun leave() { if (model.items.any { it.adjusted }) confirmExit = true else model.closeEditor() }
    BackHandler(enabled = Saver.state == null || Saver.hidden) { if (adjusting) adjusting = false else leave() }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = ::leave) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Quay lại") }
            RollingText(
                if (model.items.size > 1) "Ảnh ${pager.currentPage + 1} trên ${model.items.size}" else "Xóa khung",
                MaterialTheme.typography.titleLarge, Modifier.weight(1f).padding(start = 4.dp),
            )
            AnimatedVisibility(!adjusting && item.photo != null && !item.insets.isEmpty, enter = fadeIn() + scaleIn(bouncy(), 0.5f), exit = fadeOut() + scaleOut(targetScale = 0.6f)) {
                IconToggleButton(showOriginal, { showOriginal = it }) {
                    val flip by animateFloatAsState(if (showOriginal) 180f else 0f, settle(), label = "flip")
                    Icon(Icons.Rounded.Compare, if (showOriginal) "Xem ảnh đã xóa khung" else "Xem ảnh gốc", Modifier.graphicsLayer { rotationY = flip })
                }
            }
            IconButton(onClick = { model.remove(item) }) { Icon(Icons.Rounded.DeleteOutline, "Bỏ ảnh này khỏi danh sách") }
        }

        val stage: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier) { HorizontalPager(
                pager, Modifier.fillMaxSize(), userScrollEnabled = !adjusting,
                key = { model.items.getOrNull(it)?.id ?: it }, beyondViewportPageCount = 0,
            ) { page ->
                val shown = model.items.getOrNull(page) ?: return@HorizontalPager
                val here = page == pager.currentPage
                Box(if (here) Modifier.sharedPhoto(shown.uri, ContentScale.Crop).fillMaxSize() else Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val photo = shown.photo
                    when {
                        photo != null -> PhotoStage(
                            model, shown, photo, active = here,
                            adjusting = adjusting && here, showOriginal = showOriginal,
                            selected = selected, onSelect = { selected = it },
                        )
                        shown.failed -> Text(
                            "Không đọc được ảnh này.\nTệp có thể bị hỏng hoặc không phải ảnh.",
                            textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(32.dp),
                        )
                        else -> Opening(shown.uri)
                    }
                }
            }
                HoldHint(model, item, !adjusting, Modifier.align(Alignment.BottomCenter))
            }
        }
        val controls: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier.animateContentSize(spring(stiffness = 500f)), verticalArrangement = Arrangement.Center) {
                Summary(item, model, adjusting)
                AnimatedVisibility(adjusting && item.photo != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                    item.photo?.let { AdjustPanel(model, item, it, selected) { side -> selected = side } }
                }
                if (!adjusting) Filmstrip(model, pager.currentPage, addMore)
                Actions(model, item, adjusting) { adjusting = !adjusting; showOriginal = false }
            }
        }
        if (isShort()) Row(Modifier.weight(1f)) {
            stage(Modifier.weight(1f).fillMaxHeight())
            controls(Modifier.width(380.dp).fillMaxHeight().verticalScroll(rememberScrollState()))
        } else {
            stage(Modifier.weight(1f).fillMaxWidth())
            controls(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 640.dp).fillMaxWidth())
        }
    }

    if (confirmExit) AlertDialog(
        onDismissRequest = { confirmExit = false },
        title = { Text("Bỏ các chỉnh sửa?", style = MaterialTheme.typography.titleLarge) },
        text = { Text("Bạn đã chỉnh tay nhưng chưa lưu. Ảnh gốc trong máy không bị ảnh hưởng.") },
        confirmButton = { TextButton({ confirmExit = false; model.closeEditor() }) { Text("Bỏ chỉnh sửa") } },
        dismissButton = { TextButton({ confirmExit = false }) { Text("Ở lại") } },
        containerColor = MaterialTheme.colorScheme.surface,
    )
}

private fun describe(i: Insets): String {
    val sides = Side.entries.filter { i[it] > 0 }
    return when {
        sides.isEmpty() -> "Chưa thấy khung trong ảnh này"
        sides.size == 4 -> "Cắt khung cả bốn phía"
        else -> "Cắt " + sides.reversed().joinToString(", ") { "${i[it]} px phía ${it.label.lowercase()}" }
    }
}

private val SIDES = listOf(Side.Top, Side.Bottom, Side.Left, Side.Right)

private val Side.label get() = when (this) { Side.Left -> "Trái"; Side.Top -> "Trên"; Side.Right -> "Phải"; Side.Bottom -> "Dưới" }

@Composable
private fun Summary(item: PhotoItem, model: AppModel, adjusting: Boolean) {
    val photo = item.photo
    val title: String
    val detail: String
    when {
        photo != null && item.insets.isEmpty -> {
            title = describe(item.insets)
            detail = if (adjusting) "Kéo một cạnh trên ảnh vào tới mép khung." else "Bấm Chỉnh tay để tự chọn phần cần cắt."
        }
        photo != null -> {
            title = describe(item.insets)
            val plan = photo.plan(item.insets, model.settings.output)
            val (w, h) = photo.sizeOf(plan)
            val automatic = item.insets == photo.detected
            detail = when {
                automatic && !photo.frame.sure -> "App đoán chỗ này, bạn xem kỹ vết cắt trước khi lưu. "
                automatic && photo.frame.corner > 0 -> "Đã cắt sâu thêm ${photo.frame.corner} px để bỏ góc bo tròn. "
                else -> ""
            } + "Ảnh lưu ra $w × $h. " + when (plan.method) {
                SaveMethod.Untouched -> (if (plan.hdr) "Giữ nguyên dữ liệu gốc và HDR" else "Giữ nguyên dữ liệu JPEG gốc") +
                    if (plan.trimmed > 0) ", cắt sát thêm ${plan.trimmed} px để khỏi nén lại." else ", không nén lại."
                SaveMethod.Png -> "Lưu PNG, giữ đủ từng điểm ảnh."
                SaveMethod.Jpeg -> "Lưu JPEG ở mức nét nhất."
            }
        }
        item.failed -> { title = "Không đọc được ảnh"; detail = "Bỏ ảnh này rồi chọn ảnh khác." }
        else -> { title = "Đang tìm khung"; detail = "Chờ một chút." }
    }
    AnimatedContent(title to detail, transitionSpec = { (fadeIn(tween(220, 40)) + slideInVertically(settle()) { it / 6 }) togetherWith fadeOut(tween(110)) using SizeTransform(clip = false) }, label = "summary") { (a, b) ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(a, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Text(b, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun AdjustPanel(model: AppModel, item: PhotoItem, photo: Photo, selected: Side, onSelect: (Side) -> Unit) {
    fun nudge(by: Int) {
        val value = photo.clampInset(item.insets, selected, item.insets[selected] + by)
        model.adjust(item, item.insets.with(selected, value))
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton({ nudge(-1) }, Modifier.size(48.dp)) { Icon(Icons.Rounded.Remove, "Bớt 1 pixel phía ${selected.label.lowercase()}") }
            SlidingChoice(SIDES.size, SIDES.indexOf(selected), RoundedCornerShape(14.dp), Modifier.weight(1f)) { for (side in SIDES) {
                val on = side == selected
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                        .selectable(on, role = Role.RadioButton) { onSelect(side) }.heightIn(min = 52.dp).padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                ) {
                    Text(side.label, style = MaterialTheme.typography.labelMedium, color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${item.insets[side]}", style = MaterialTheme.typography.titleSmall, color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface)
                }
            } }
            FilledTonalIconButton({ nudge(1) }, Modifier.size(48.dp)) { Icon(Icons.Rounded.Add, "Thêm 1 pixel phía ${selected.label.lowercase()}") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            TextButton({ model.adjust(item, photo.detected) }, enabled = item.insets != photo.detected) { Text("Tự tìm lại") }
            val same = model.sameSize(item).size
            if (same > 0) TextButton({ model.applyToSameSize(item) }) { Text("Áp dụng cho $same ảnh cùng cỡ") }
        }
    }
}

@Composable
private fun Filmstrip(model: AppModel, current: Int, addMore: () -> Unit) {
    val list = rememberLazyListState()
    LaunchedEffect(current) { list.animateScrollToItem((current - 2).coerceAtLeast(0)) }
    LazyRow(state = list, contentPadding = PaddingValues(horizontal = 24.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(model.items, key = { _, it -> it.id }) { i, item ->
            val on = i == current
            val ring by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else Color.Transparent, label = "ring")
            val grow = animateFloatAsState(if (on) 1f else 0.88f, bouncy(), label = "grow")
            Box(
                Modifier.animateItem(placementSpec = settle()).graphicsLayer { scaleX = grow.value; scaleY = grow.value }.size(54.dp).border(2.dp, ring, RoundedCornerShape(14.dp)).padding(4.dp)
                    .clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .selectable(on, role = Role.Tab) { model.current = i },
                contentAlignment = Alignment.Center,
            ) {
                val photo = item.photo
                val early = if (photo == null) rememberThumbnail(item.uri, 360) else null // cùng cỡ với lưới quét nên thường có sẵn
                val image = photo?.thumbnail?.asImageBitmap() ?: early
                if (image != null) Image(image, "Ảnh ${i + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else if (!item.failed) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                if (item.failed || (photo != null && item.insets.isEmpty)) Box(
                    Modifier.align(Alignment.TopEnd).padding(4.dp).size(9.dp).background(MaterialTheme.colorScheme.error, CircleShape),
                )
            }
        }
        item(key = "add") {
            Box(
                Modifier.size(54.dp).padding(4.dp).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable(role = Role.Button, onClick = addMore),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.Add, "Thêm ảnh", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun Actions(model: AppModel, item: PhotoItem, adjusting: Boolean, toggleAdjust: () -> Unit) {
    val ready = model.ready().size
    val loading = model.items.any { it.photo == null && !it.failed }
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 14.dp)) {
        // Nút phụ co lại nhường chỗ, nút chính nở ra và đổi thành Xong.
        AnimatedVisibility(!adjusting, enter = fadeIn() + expandHorizontally(settle()), exit = fadeOut() + shrinkHorizontally(settle())) {
            val source = remember { MutableInteractionSource() }
            OutlinedButton(
                toggleAdjust, Modifier.padding(end = 10.dp).pressable(source).heightIn(min = 54.dp), enabled = item.photo != null,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline), interactionSource = source,
            ) { Text("Chỉnh tay", style = MaterialTheme.typography.labelLarge, softWrap = false) }
        }
        BigButton(
            if (adjusting) "Xong" else if (ready > 1) "Lưu $ready ảnh" else "Lưu ảnh",
            { if (adjusting) toggleAdjust() else model.save() }, Modifier.weight(1f), enabled = adjusting || ready > 0 && !loading,
        )
    }
}

/** Trong lúc đọc ảnh gốc: hiện ngay ảnh nhỏ ở đúng chỗ, một vệt sáng lướt qua lại. */
@Composable
private fun Opening(uri: Uri) {
    val image = rememberThumbnail(uri, 360) ?: return CircularProgressIndicator(strokeWidth = 3.dp)
    val sweep = rememberInfiniteTransition(label = "opening").animateFloat(-0.4f, 1.4f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "opening")
    val light = MaterialTheme.colorScheme.background
    Canvas(Modifier.fillMaxSize().padding(16.dp).semantics { contentDescription = "Đang mở ảnh" }) {
        val k = min(size.width / image.width, size.height / image.height)
        val w = image.width * k
        val h = image.height * k
        val at = Offset((size.width - w) / 2, (size.height - h) / 2)
        drawImage(image, dstOffset = IntOffset(at.x.roundToInt(), at.y.roundToInt()), dstSize = IntSize(w.roundToInt(), h.roundToInt()), filterQuality = FilterQuality.Medium)
        clipRect(at.x, at.y, at.x + w, at.y + h) {
            val y = at.y + h * sweep.value
            val half = h * 0.28f
            drawRect(Brush.verticalGradient(listOf(light.copy(alpha = 0f), light.copy(alpha = 0.34f), light.copy(alpha = 0f)), y - half, y + half), Offset(at.x, y - half), Size(w, half * 2))
        }
    }
}

/** Mẹo chỉ hiện đúng một lần, sau khi người dùng thấy ảnh đầu tiên được cắt. */
@Composable
private fun HoldHint(model: AppModel, item: PhotoItem, allowed: Boolean, modifier: Modifier) {
    var shown by remember { mutableStateOf(false) }
    val ready = item.revealed && !item.insets.isEmpty && allowed
    LaunchedEffect(ready) {
        if (!ready || model.settings.hinted && !shown) { shown = false; return@LaunchedEffect }
        delay(1100)
        shown = true
        model.settings.hinted = true
        delay(5000)
        shown = false
    }
    AnimatedVisibility(shown, modifier.padding(20.dp), enter = fadeIn() + slideInVertically(bouncy()) { it }, exit = fadeOut() + slideOutVertically { it / 2 }) {
        Text(
            "Nhấn giữ ảnh để so với bản gốc", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.inverseOnSurface,
            modifier = Modifier.background(MaterialTheme.colorScheme.inverseSurface, CircleShape).padding(horizontal = 18.dp, vertical = 11.dp),
        )
    }
}

/** Hàng lựa chọn mà ô nền trượt từ mục cũ sang mục mới. */
@Composable
fun SlidingChoice(count: Int, selected: Int, shape: RoundedCornerShape, modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val at = animateFloatAsState(selected.toFloat(), spring(0.72f, 420f), label = "choice")
    val fill = MaterialTheme.colorScheme.primaryContainer
    Row(
        modifier.drawBehind {
            val w = size.width / count
            translate(left = w * at.value) { drawOutline(shape.createOutline(Size(w, size.height), layoutDirection, this), fill) }
        }, content = content,
    )
}
