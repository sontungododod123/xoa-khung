package com.xoakhung.app.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.xoakhung.app.AppModel
import com.xoakhung.app.Screen

@Composable
fun HomeScreen(model: AppModel, pickPhotos: () -> Unit, pickFiles: () -> Unit, openScan: () -> Unit) {
    val context = LocalContext.current
    val time = remember { Daytime.now() }
    // Chỉ dàn cảnh một lần khi mở app; quay lại từ màn hình khác thì mọi thứ đã ở sẵn chỗ.
    val play = remember { !model.greeted }
    val start = model.opened
    LaunchedEffect(start) { if (start) model.greeted = true }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 8.dp).appear(1, start, play), verticalAlignment = Alignment.CenterVertically) {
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
                        if (maxHeight > 110.dp) CutIllustration(Modifier.padding(bottom = 28.dp).widthIn(max = 380.dp).aspectRatio(1.22f).appear(0, start, play), start, time)
                    }
                    Text(time.greeting, Modifier.appear(2, start, play), style = MaterialTheme.typography.displaySmall)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Đưa ảnh có khung vào, nhận lại đúng tấm ảnh gốc bên trong.", Modifier.appear(3, start, play),
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        val tools: @Composable () -> Unit = {
            LibraryCard(model, openScan, Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 560.dp).fillMaxWidth().appear(4, start, play))
            AnimatedVisibility(model.recent.isNotEmpty(), enter = fadeIn() + expandVertically(settle()), exit = fadeOut() + shrinkVertically()) {
                Column(Modifier.widthIn(max = 568.dp).fillMaxWidth().appear(5, start, play)) {
                    Text("Đã lưu gần đây", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp))
                    LazyRow(contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(model.recent, key = { it }) { uri -> RecentThumb(uri, Modifier.animateItem(placementSpec = settle())) { viewImage(context, uri) } }
                    }
                }
            }
            Composer(pickPhotos, pickFiles, Modifier.appear(6, start, play))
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
private fun Composer(pickPhotos: () -> Unit, pickFiles: () -> Unit, modifier: Modifier) {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    // Dấu cộng xoay một góc vuông khi nhấn, nhả tay thì xoay về.
    val turn = animateFloatAsState(if (down) 90f else 0f, bouncy(), label = "turn")
    Surface(
        onClick = pickPhotos, interactionSource = source,
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 3.dp,
        modifier = modifier.pressable(source, 0.98f).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 14.dp).widthIn(max = 560.dp).fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 12.dp)) {
            Text("Chọn ảnh cần xóa khung", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SourceChip(Icons.Rounded.PhotoLibrary, "Thư viện", pickPhotos)
                SourceChip(Icons.Rounded.FolderOpen, "Tệp", pickFiles)
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Add, null, Modifier.graphicsLayer { rotationZ = turn.value }, tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
    }
}

@Composable
private fun SourceChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Row(
        Modifier.pressable(source, 0.94f).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(source, LocalIndication.current, role = Role.Button, onClick = onClick).height(44.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurface)
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun RecentThumb(uri: Uri, modifier: Modifier, onClick: () -> Unit) {
    val image = rememberThumbnail(uri, 240)
    val source = remember { MutableInteractionSource() }
    val shown = animateFloatAsState(if (image == null) 0f else 1f, tween(320), label = "photo")
    Box(
        modifier.pressable(source, 0.92f).size(68.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(source, LocalIndication.current, onClickLabel = "Mở ảnh", onClick = onClick),
    ) {
        image?.let { Image(it, "Ảnh đã lưu", Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }, contentScale = ContentScale.Crop) }
    }
}

fun viewImage(context: Context, uri: Uri) {
    val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "image/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { context.startActivity(intent) }
}
