package com.xoakhung.app.ui

import android.net.Uri
import android.util.LruCache
import android.util.Size as PixelSize
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ImageSearch
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.xoakhung.app.AppModel
import com.xoakhung.app.Framed
import com.xoakhung.app.Library
import com.xoakhung.app.SaveState
import com.xoakhung.app.Saver
import com.xoakhung.app.Screen
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private fun count(n: Int) = "%,d".format(Locale.forLanguageTag("vi"), n)

private val thumbnails = object : LruCache<Uri, ImageBitmap>(48 * 1024) {
    override fun sizeOf(key: Uri, value: ImageBitmap) = value.width * value.height * 4 / 1024
}

/** Vài làn là đủ: cuộn nhanh thì ảnh đã trôi qua bị hủy ngay trong hàng chờ, không tranh máy với ảnh đang nhìn thấy. */
private val thumbnailLane = Dispatchers.IO.limitedParallelism(4)

@Composable
fun rememberThumbnail(uri: Uri, size: Int): ImageBitmap? {
    val context = LocalContext.current
    var image by remember(uri) { mutableStateOf(thumbnails[uri]) }
    LaunchedEffect(uri) {
        if (image == null) image = withContext(thumbnailLane) {
            runCatching { context.contentResolver.loadThumbnail(uri, PixelSize(size, size), null).asImageBitmap().apply { prepareToDraw() } }.getOrNull()
        }?.also { thumbnails.put(uri, it) }
    }
    return image
}

/** Mọi ảnh có khung trong máy; bỏ chọn tấm nào muốn giữ rồi xóa khung một lượt. */
@Composable
fun ScanScreen(model: AppModel, allow: () -> Unit, pickPhotos: () -> Unit, trash: ((Collection<Uri>) -> Unit)?) {
    val library = model.library
    val photos = library.framed
    val selected = model.selected().size
    // Lưới ảnh rơi vào lần lượt lúc mới mở; cuộn xuống sau đó thì không diễn lại.
    var entering by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(photos.isNotEmpty()) { if (photos.isNotEmpty()) { delay(900); entering = false } }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ model.screen = Screen.Home }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Quay lại") }
            Text("Ảnh có khung", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).padding(start = 4.dp))
            if (photos.isNotEmpty()) TextButton({
                if (selected == photos.size) model.skipped += photos.map { it.id } else model.skipped.clear()
            }) { Text(if (selected == photos.size) "Bỏ chọn hết" else "Chọn hết") }
        }
        if (library.access == Library.Access.None) {
            Notice(
                "Cho app xem thư viện ảnh", "App sẽ tìm mọi ảnh có khung để bạn xóa một lượt. Việc tìm chạy ngay trên máy, ảnh không gửi đi đâu cả.",
                "Cho phép xem ảnh", allow,
            )
            return@Column
        }
        Status(library)
        Banner(library.access == Library.Access.Some, "App mới chỉ xem được các ảnh bạn chọn. Bấm để cho phép tất cả.", allow)
        val spare = library.spare.size
        Banner(spare > 0 && trash != null && !Saver.isRunning, "${count(spare)} ảnh gốc đã có bản sạch. Bấm để chuyển vào thùng rác.") { trash?.invoke(library.spare.toList()) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (photos.isNotEmpty()) LazyVerticalStaggeredGrid(
                StaggeredGridCells.Adaptive(108.dp), Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 110.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalItemSpacing = 8.dp,
            ) {
                itemsIndexed(photos, key = { _, it -> it.id }) { i, photo ->
                    Tile(photo, photo.id !in model.skipped, { model.toggle(photo.id) }, { model.add(listOf(photo.uri)) }, Modifier.animateItem(placementSpec = settle()).appear(i.coerceAtMost(14), play = entering))
                }
            } else if (library.scanned) Notice(
                if (library.access == Library.Access.Some) "Chưa thấy ảnh nào có khung" else "Không còn ảnh nào có khung",
                "Nếu app bỏ sót tấm nào, bạn chọn tay tấm đó.", "Chọn ảnh", pickPhotos, clean = true,
            ) else Column(Modifier.align(Alignment.Center)) { Searching(true) }

            androidx.compose.animation.AnimatedVisibility(
                selected > 0, Modifier.align(Alignment.BottomCenter),
                enter = slideInVertically(bouncy()) { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
            ) {
                val shade = MaterialTheme.colorScheme.background
                Box(
                    Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to shade.copy(alpha = 0f), 0.35f to shade)).padding(start = 20.dp, end = 20.dp, top = 28.dp, bottom = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BigButton(
                        if (Saver.isRunning) "Xem tiến độ" else "Xóa khung ${count(selected.coerceAtLeast(1))} ảnh",
                        { if (Saver.isRunning) Saver.hidden = false else model.cleanSelected() }, Modifier.widthIn(max = 520.dp).fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun Banner(visible: Boolean, text: String, onClick: () -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(RoundedCornerShape(18.dp)).background(MaterialTheme.colorScheme.primaryContainer)
                .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        ) { Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer) }
    }
}

@Composable
private fun Status(library: Library) {
    val progress = library.progress
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 8.dp)) {
        RollingText(
            when {
                progress != null -> "Đã xem ${count(progress.first)} trên ${count(progress.second)} ảnh, thấy ${count(library.framed.size)} ảnh có khung"
                library.framed.isNotEmpty() -> "Phần tô màu sẽ bị cắt. Bấm để bỏ chọn ảnh."
                else -> ""
            },
            MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AnimatedVisibility(progress != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            WaveProgress(progress?.let { it.first.toFloat() / it.second } ?: 1f, Modifier.fillMaxWidth().padding(top = 10.dp))
        }
    }
}

/** Ảnh trong lưới: phần khung sẽ cắt được tô màu. */
@Composable
private fun Tile(photo: Framed, on: Boolean, toggle: () -> Unit, open: () -> Unit, modifier: Modifier) {
    val image = rememberThumbnail(photo.uri, 360)
    val haptic = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val chosen by animateFloatAsState(if (on) 1f else 0f, spring(stiffness = 600f), label = "chosen")
    val shown by animateFloatAsState(if (image == null) 0f else 1f, tween(360), label = "photo")
    val accent = MaterialTheme.colorScheme.primary
    val w = photo.size.width.toFloat()
    val h = photo.size.height.toFloat()
    Box(
        modifier.sharedPhoto(photo.uri).pressable(source, 0.95f).fillMaxWidth().aspectRatio((w / h).coerceIn(0.4f, 2.5f)).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .toggleable(on, source, LocalIndication.current, role = Role.Checkbox) { haptic.performHapticFeedback(if (it) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff); toggle() }.semantics { contentDescription = "Ảnh có khung" },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            image?.let { drawImage(it, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), alpha = lerp(0.4f, 1f, chosen) * shown, filterQuality = FilterQuality.Medium) }
            if (image == null || chosen == 0f) return@Canvas
            val i = photo.insets
            val l = i.left / w * size.width
            val t = i.top / h * size.height
            val r = size.width - i.right / w * size.width
            val b = size.height - i.bottom / h * size.height
            val shade = accent.copy(alpha = 0.62f * chosen * shown)
            drawRect(shade, Offset.Zero, Size(size.width, t))
            drawRect(shade, Offset(0f, b), Size(size.width, size.height - b))
            drawRect(shade, Offset(0f, t), Size(l, b - t))
            drawRect(shade, Offset(r, t), Size(size.width - r, b - t))
        }
        Tick(on, Modifier.align(Alignment.TopEnd).padding(7.dp))
        Box(
            Modifier.align(Alignment.TopStart).size(44.dp).clickable(role = Role.Button, onClickLabel = "Xem và chỉnh", onClick = open),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(26.dp).background(Color.Black.copy(alpha = 0.42f), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.OpenInFull, "Xem và chỉnh ảnh này", Modifier.size(14.dp), tint = Color.White)
            }
        }
    }
}

@Composable
private fun Tick(on: Boolean, modifier: Modifier) {
    val fill by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.28f), label = "tick")
    val grow by animateFloatAsState(if (on) 1f else 0f, spring(0.5f, 700f), label = "grow")
    Box(modifier.size(26.dp).background(fill, CircleShape).border(1.5.dp, Color.White, CircleShape), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Check, null, Modifier.size(16.dp).graphicsLayer { scaleX = grow; scaleY = grow }, tint = Color.White)
    }
}

/** Màn hình trống: nói rõ chuyện gì đang diễn ra và bấm gì tiếp. */
@Composable
private fun Notice(title: String, detail: String, action: String, onClick: () -> Unit, clean: Boolean = false) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.appear(0)) { Searching(running = false, clean) }
        Spacer(Modifier.height(26.dp))
        Text(title, Modifier.appear(1), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(detail, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.appear(2).widthIn(max = 420.dp))
        Spacer(Modifier.height(24.dp))
        BigButton(action, onClick, Modifier.appear(3))
    }
}

/** Lưới ảnh nhỏ với đường quét chạy qua; tấm nào có khung thì dải khung sáng lên. [clean]: không còn tấm nào có khung. */
@Composable
fun Searching(running: Boolean, clean: Boolean = false) {
    val moving = if (!running) null else rememberInfiniteTransition(label = "sweep")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(2200, easing = LinearEasing), RepeatMode.Reverse), label = "sweep")
    val paper = MaterialTheme.colorScheme.surface
    val edge = MaterialTheme.colorScheme.outlineVariant
    val accent = MaterialTheme.colorScheme.primary
    Box(Modifier.size(228.dp, 176.dp).semantics { contentDescription = if (running) "Đang tìm ảnh có khung" else "" }) {
    // Ảnh nhỏ nằm ở lớp riêng: đường quét chạy thì chỉ vẽ lại phần sáng, không vẽ lại mười hai phong cảnh.
    Canvas(Modifier.matchParentSize().graphicsLayer { }) { tiles { at, tile, index, bar ->
        val round = CornerRadius(7.dp.toPx())
        drawRoundRect(edge, at - Offset(1f, 1f), Size(tile.width + 2f, tile.height + 2f), round)
        drawRoundRect(paper, at, tile, round)
        val inner = Rect(at + Offset(3f, 3f), Size(tile.width - 6f, tile.height - 6f - if (isFramed(index, clean)) bar else 0f))
        clipPath(Path().apply { addRoundRect(RoundRect(inner, CornerRadius(5.dp.toPx()))) }) {
            drawLandscape(inner.left, inner.top, inner.width, inner.height, Daytime.entries[(index * 3 + index / 4) % 4])
        }
    } }
    Canvas(Modifier.matchParentSize()) {
        val gap = 10.dp.toPx()
        val h = (size.height - gap * 2) / 3
        val y = size.height * (moving?.value ?: 0.62f)
        tiles { at, tile, index, bar ->
            if (!isFramed(index, clean)) return@tiles
            val lit = (1f - kotlin.math.abs(y - at.y - h) / (h * 1.1f)).coerceIn(if (running) 0.22f else 0.85f, 1f)
            drawRoundRect(accent.copy(alpha = lit), at + Offset(3f, h - bar), Size(tile.width - 6f, bar - 3f), CornerRadius(3.dp.toPx()))
        }
        if (running) {
            drawRect(Brush.verticalGradient(listOf(accent.copy(alpha = 0f), accent.copy(alpha = 0.18f)), y - h, y), Offset(-gap, y - h), Size(size.width + gap * 2, h))
            drawLine(accent, Offset(-gap, y), Offset(size.width + gap, y), 2.5.dp.toPx())
        }
    }
    }
}

private fun isFramed(index: Int, clean: Boolean) = !clean && (index % 5 == 1 || index == 10)

private inline fun DrawScope.tiles(draw: DrawScope.(at: Offset, tile: Size, index: Int, bar: Float) -> Unit) {
    val gap = 10.dp.toPx()
    val tile = Size((size.width - gap * 3) / 4, (size.height - gap * 2) / 3)
    for (i in 0 until 12) draw(Offset(i % 4 * (tile.width + gap), i / 4 * (tile.height + gap)), tile, i, tile.height * 0.24f)
}

/** Lối vào tính năng quét ở màn hình chính; cũng là chỗ xem lại việc đang chạy nền. */
@Composable
fun LibraryCard(model: AppModel, openScan: () -> Unit, modifier: Modifier) {
    val library = model.library
    val job = Saver.state.takeIf { Saver.hidden }
    val progress = library.progress
    val found = library.framed.size
    val (title, detail) = when {
        job is SaveState.Running -> "Đang xóa khung ${count(job.done)} trên ${count(job.total)}" to (remaining(job)?.replaceFirstChar(Char::uppercase) ?: "Bạn cứ dùng máy bình thường")
        job is SaveState.Done -> "Đã xóa khung ${count(job.saved.size)} ảnh" to "Bấm để xem kết quả"
        library.access == Library.Access.None -> "Tìm ảnh có khung trong máy" to "Quét cả thư viện rồi xóa một lượt"
        progress != null && progress.second > 20 -> "Đang tìm ảnh có khung" to "Đã xem ${count(progress.first)} trên ${count(progress.second)} ảnh"
        found > 0 -> "Có ${count(found)} ảnh còn khung" to "Xem lại rồi xóa một lượt"
        library.access == Library.Access.Some -> "Tìm ảnh có khung trong máy" to "Mới xem được các ảnh bạn chọn"
        else -> "Tìm ảnh có khung trong máy" to if (library.scanned) "Không còn ảnh nào có khung" else "Quét cả thư viện rồi xóa một lượt"
    }
    val source = remember { MutableInteractionSource() }
    Surface(
        onClick = { if (job != null) Saver.hidden = false else openScan() }, interactionSource = source,
        shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = modifier.pressable(source, 0.98f),
    ) {
        Column {
            Row(Modifier.padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                AnimatedContent(found > 0 && job == null, label = "lead", transitionSpec = { (fadeIn() + scaleIn(bouncy(), 0.5f)) togetherWith (fadeOut() + scaleOut(targetScale = 0.7f)) }) { pile ->
                    if (pile) Pile(library.framed.take(3)) else Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(15.dp)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.ImageSearch, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                Column(Modifier.weight(1f)) {
                    RollingText(title, MaterialTheme.typography.titleMedium)
                    RollingText(detail, MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            val share = when { job is SaveState.Running -> job.done.toFloat() / job.total; progress != null && progress.second > 20 -> progress.first.toFloat() / progress.second; else -> null }
            AnimatedVisibility(share != null) {
                WaveProgress(share ?: 1f, Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp))
            }
        }
    }
}

/** Ba tấm ảnh mới nhất xếp chồng lệch nhau. */
@Composable
private fun Pile(photos: List<Framed>) {
    val spread = remember { Animatable(0f) }
    LaunchedEffect(Unit) { spread.animateTo(1f, bouncy()) }
    Box(Modifier.size(52.dp)) {
        photos.forEachIndexed { i, photo ->
            val image = rememberThumbnail(photo.uri, 360)
            Box(
                Modifier.align(Alignment.Center).graphicsLayer { translationX = (i - 1) * 5.dp.toPx() * spread.value; rotationZ = (i - 1) * 9f * spread.value }.size(34.dp, 42.dp)
                    .clip(RoundedCornerShape(8.dp)).background(MaterialTheme.colorScheme.outlineVariant).border(1.5.dp, MaterialTheme.colorScheme.surface, RoundedCornerShape(8.dp)),
            ) { image?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.BottomCenter) } }
        }
    }
}
