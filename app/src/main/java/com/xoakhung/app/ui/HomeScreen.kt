package com.xoakhung.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.xoakhung.app.AppModel
import com.xoakhung.app.Screen
import java.util.Calendar

@Composable
fun HomeScreen(model: AppModel, pickPhotos: () -> Unit, pickFiles: () -> Unit, openScan: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier.fillMaxSize().safeDrawingPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Xóa Khung", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = { model.screen = Screen.Settings }) {
                Icon(Icons.Rounded.Settings, "Cài đặt", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val intro: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.Start, modifier = Modifier.widthIn(max = 520.dp).padding(horizontal = 24.dp)) {
                    BoxWithConstraints(Modifier.weight(1f, fill = false).align(Alignment.CenterHorizontally)) {
                        // Máy nhỏ, chữ to thì nhường chỗ cho nội dung.
                        if (maxHeight > 110.dp) CutIllustration(Modifier.padding(bottom = 28.dp).widthIn(max = 380.dp).aspectRatio(1.22f))
                    }
                    Text(greeting(), style = MaterialTheme.typography.displaySmall)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Đưa ảnh có khung vào, nhận lại đúng tấm ảnh gốc bên trong.",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        val tools: @Composable () -> Unit = {
            LibraryCard(model, openScan, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 560.dp).fillMaxWidth())
            if (model.recent.isNotEmpty()) {
                Column(Modifier.widthIn(max = 568.dp).fillMaxWidth()) {
                    Text("Đã lưu gần đây", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(model.recent, key = { it }) { uri -> RecentThumb(uri) { viewImage(context, uri) } }
                    }
                }
            }
            Composer(pickPhotos, pickFiles)
        }
        if (isShort()) Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            intro(Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) { tools() }
        } else {
            intro(Modifier.weight(1f).fillMaxWidth())
            tools()
        }
    }
}

/** Khung chọn ảnh ở đáy màn hình: vùng chạm chính của cả ứng dụng. */
@Composable
private fun Composer(pickPhotos: () -> Unit, pickFiles: () -> Unit) {
    Surface(
        onClick = pickPhotos,
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 3.dp,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 14.dp).widthIn(max = 560.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 12.dp)) {
            Text("Chọn ảnh cần xóa khung", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SourceChip(Icons.Rounded.PhotoLibrary, "Thư viện", pickPhotos)
                SourceChip(Icons.Rounded.FolderOpen, "Tệp", pickFiles)
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
    }
}

@Composable
private fun SourceChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(role = Role.Button, onClick = onClick).height(44.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface)
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun RecentThumb(uri: Uri, onClick: () -> Unit) {
    val image = rememberThumbnail(uri, 240)
    Box(
        Modifier.size(68.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClickLabel = "Mở ảnh", onClick = onClick),
    ) {
        image?.let { Image(it, "Ảnh đã lưu", Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

private fun greeting() = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 4..10 -> "Chào buổi sáng"
    in 11..13 -> "Chào buổi trưa"
    in 14..17 -> "Chào buổi chiều"
    else -> "Chào buổi tối"
}

fun viewImage(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(intent) }
}

/** Tấm ảnh nhỏ bị cắt rời dải khung. Chạy một lần khi mở màn hình, chạm vào để xem lại. */
@Composable
private fun CutIllustration(modifier: Modifier) {
    var plays by rememberSaveable { mutableIntStateOf(0) }
    val time = remember { Animatable(0f) }
    LaunchedEffect(plays) {
        time.snapTo(0f)
        time.animateTo(1f, tween(2600, delayMillis = 350, easing = LinearEasing))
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
        val t = time.value
        fun phase(from: Float, to: Float) = ((t - from) / (to - from)).coerceIn(0f, 1f)
        val scan = easeInOut(phase(0f, 0.34f))
        val fall = easeOut(phase(0.42f, 0.86f))

        val w = size.width * 0.80f
        val photoH = w * 0.62f
        val barH = w * 0.15f
        val left = (size.width - w) / 2
        val top = lerp(size.height * 0.5f - (photoH + barH) / 2, size.height * 0.03f, easeInOut(phase(0.42f, 0.8f)))
        val radius = w * 0.035f

        val barRect = Rect(left, top + photoH, left + w, top + photoH + barH)
        withTransform({
            translate(left = w * 0.02f * fall, top = barH * 0.85f * fall)
            rotate(6.5f * fall, Offset(left, barRect.top))
        }) { drawBar(barRect, radius, fall, frame, line, ink) }

        val photo = Path().apply {
            val r = CornerRadius(radius)
            val b = CornerRadius(radius * 0.4f * fall)
            addRoundRect(RoundRect(Rect(left, top, left + w, top + photoH), r, r, b, b))
        }
        clipPath(photo) { drawLandscape(left, top, w, photoH) }

        // Đường quét đi xuống rồi dừng đúng ranh giới, sau đó mờ đi khi dải khung rời ra.
        val scanAlpha = (phase(0f, 0.05f) - phase(0.44f, 0.56f)).coerceIn(0f, 1f)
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

private fun easeInOut(x: Float) = if (x < 0.5f) 4 * x * x * x else 1 - (-2 * x + 2).let { it * it * it } / 2

/** Rơi rồi nảy nhẹ một nhịp trước khi nằm yên. */
private fun easeOut(x: Float): Float {
    val c = 1.4f
    val p = x - 1
    return 1 + (c + 1) * p * p * p + c * p * p
}

private fun DrawScope.drawBar(r: Rect, radius: Float, detached: Float, fill: Color, line: Color, ink: Color) {
    val bottom = CornerRadius(radius)
    val topCorner = CornerRadius(radius * 0.4f * detached.coerceIn(0f, 1f))
    val shape = Path().apply { addRoundRect(RoundRect(r, topCorner, topCorner, bottom, bottom)) }
    drawPath(shape, fill)
    drawPath(shape, line, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
    fun strip(x: Float, y: Float, width: Float, height: Float, alpha: Float) = drawRoundRect(
        ink.copy(alpha = alpha), Offset(r.left + r.width * x, r.top + r.height * y), Size(r.width * width, r.height * height), CornerRadius(r.height),
    )
    strip(0.05f, 0.30f, 0.27f, 0.17f, 0.85f)
    strip(0.05f, 0.60f, 0.17f, 0.10f, 0.35f)
    listOf(0xFFE9B99F, 0xFFC6613F, 0xFF8C9A84, 0xFF3D4F45).forEachIndexed { i, c ->
        drawCircle(Color(c), r.height * 0.12f, Offset(r.left + r.width * (0.72f + i * 0.065f), r.top + r.height * 0.38f))
    }
    strip(0.70f, 0.64f, 0.24f, 0.10f, 0.35f)
}

private fun DrawScope.drawLandscape(x: Float, y: Float, w: Float, h: Float) {
    drawRect(Brush.verticalGradient(listOf(Color(0xFFEBC4A6), Color(0xFFF6E3CF)), y, y + h * 0.75f), Offset(x, y), Size(w, h))
    drawCircle(Color(0xFFD9734E), h * 0.13f, Offset(x + w * 0.70f, y + h * 0.36f))
    fun hill(color: Long, vararg pts: Float) = drawPath(Path().apply {
        moveTo(x, y + h)
        lineTo(x, y + h * pts[0])
        for (i in 1 until pts.size step 4) quadraticTo(x + w * pts[i], y + h * pts[i + 1], x + w * pts[i + 2], y + h * pts[i + 3])
        lineTo(x + w, y + h)
        close()
    }, Color(color))
    hill(0xFFB9BFA6, 0.60f, 0.18f, 0.38f, 0.40f, 0.56f, 0.70f, 0.78f, 1f, 0.50f)
    hill(0xFF7F907A, 0.78f, 0.25f, 0.56f, 0.52f, 0.72f, 0.78f, 0.86f, 1f, 0.66f)
    hill(0xFF3D4F45, 0.92f, 0.30f, 0.76f, 0.58f, 0.88f, 0.80f, 0.98f, 1f, 0.84f)
}
