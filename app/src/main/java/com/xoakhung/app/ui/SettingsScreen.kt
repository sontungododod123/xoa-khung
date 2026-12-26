package com.xoakhung.app.ui

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.xoakhung.app.AppModel
import com.xoakhung.app.BuildConfig
import com.xoakhung.app.Output
import com.xoakhung.app.PhotoStore
import com.xoakhung.app.Screen
import com.xoakhung.app.ThemeMode
import com.xoakhung.app.UpdateState
import com.xoakhung.app.Updater
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(model: AppModel) {
    val context = LocalContext.current
    val s = model.settings
    val reveal = LocalThemeReveal.current
    val scope = rememberCoroutineScope()
    val systemDark = isSystemInDarkTheme()
    var modes by remember { mutableStateOf(Rect.Zero) }
    fun change(mode: ThemeMode, index: Int) {
        fun dark(m: ThemeMode) = m == ThemeMode.Dark || m == ThemeMode.System && systemDark
        if (reveal == null || dark(mode) == dark(s.theme)) s.set(mode)
        else scope.launch { reveal.play(Offset(modes.left + modes.width * (index + 0.5f) / 3, modes.center.y)) { s.set(mode) } }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(Modifier.padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ model.screen = Screen.Home }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Quay lại") }
            Text("Cài đặt", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 4.dp))
        }
        Column(
            Modifier.verticalScroll(rememberScrollState()).align(Alignment.CenterHorizontally).widthIn(max = 600.dp).padding(horizontal = 16.dp),
        ) {
            Group("Ảnh lưu ra", 0) {
                Choice("Tự động", "Giữ nguyên dữ liệu JPEG khi có thể, còn lại lưu PNG. Không mất chất lượng.", s.output == Output.Auto) { s.set(Output.Auto) }
                Choice("Luôn PNG", "Giữ đủ từng điểm ảnh, file nặng hơn.", s.output == Output.Png) { s.set(Output.Png) }
                Choice("Luôn JPEG", "File nhẹ. Ảnh nào không cắt nguyên gốc được thì nén lại một lần ở mức nét nhất.", s.output == Output.Jpeg) { s.set(Output.Jpeg) }
            }
            Group("Riêng tư", 1) {
                Row(
                    Modifier.fillMaxWidth().toggleable(!s.keepMetadata, role = Role.Switch) { s.keepMetadata(!it) }.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Labels("Xóa thông tin ẩn trong ảnh", "Bỏ vị trí chụp, thời gian và tên máy khỏi ảnh lưu ra.", Modifier.weight(1f))
                    Switch(!s.keepMetadata, null, Modifier.padding(start = 14.dp))
                }
            }
            Group("Giao diện", 2) {
                SlidingChoice(3, s.theme.ordinal, RoundedCornerShape(16.dp), Modifier.padding(6.dp).onGloballyPositioned { modes = it.boundsInRoot() }) {
                    for ((mode, label) in listOf(ThemeMode.System to "Theo máy", ThemeMode.Light to "Sáng", ThemeMode.Dark to "Tối")) {
                        val on = s.theme == mode
                        Row(
                            Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).selectable(on, role = Role.RadioButton) { change(mode, mode.ordinal) }.heightIn(min = 48.dp),
                            Arrangement.Center, Alignment.CenterVertically,
                        ) { Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface) }
                    }
                }
            }
            Group("Ứng dụng", 3) {
                val update = Updater.state
                Action(
                    Icons.Rounded.SystemUpdate, "Kiểm tra bản mới",
                    when (update) {
                        UpdateState.Checking -> "Đang kiểm tra"
                        UpdateState.CheckFailed -> "Chưa kiểm tra được. Bấm để thử lại khi có mạng."
                        is UpdateState.Pending -> "Có bản ${update.release.name}"
                        else -> "Đang dùng bản mới nhất, ${BuildConfig.VERSION_NAME}"
                    },
                ) { model.checkUpdate(force = true) }
                Action(Icons.Rounded.FileDownload, "Tải lại file APK", "Lưu XoaKhung-${BuildConfig.VERSION_NAME}.apk vào thư mục Download") { model.saveApk() }
                Action(Icons.Rounded.Share, "Gửi ứng dụng cho người khác", "Chia sẻ file APK qua Zalo, Messenger, Quick Share…") {
                    model.saveApk { shareApk(context, it) }
                }
                Action(Icons.Rounded.AutoAwesome, "Xem lại giới thiệu", "Ba trang mở đầu của ứng dụng") { model.screen = Screen.Welcome }
                Action(Icons.Rounded.Code, "Trang GitHub", "Mã nguồn và mọi bản đã phát hành") { openLink(context, Updater.REPO_URL) }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun openLink(context: Context, url: String) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) } }

private fun shareApk(context: Context, uri: Uri) = share(context, PhotoStore.APK_MIME, listOf(uri))

fun share(context: Context, mime: String, uris: List<Uri>) {
    val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0])
    else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
    // ClipData cấp quyền đọc cho cả hộp chia sẻ, để nó hiện được tên và ảnh xem trước.
    send.setType(mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).clipData =
        ClipData(null, arrayOf(mime), ClipData.Item(uris[0])).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
    context.startActivity(Intent.createChooser(send, null))
}

@Composable
private fun Group(title: String, order: Int, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.appear(order)) {
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 18.dp, top = 20.dp, bottom = 8.dp))
    Surface(shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface) { Column(content = content) }
}

@Composable
private fun Labels(title: String, detail: String, modifier: Modifier = Modifier) = Column(modifier) {
    Text(title, style = MaterialTheme.typography.bodyLarge)
    Spacer(Modifier.height(2.dp))
    Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Choice(title: String, detail: String, selected: Boolean, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Labels(title, detail, Modifier.weight(1f))
    RadioButton(selected, null, Modifier.padding(start = 14.dp))
}

@Composable
private fun Action(icon: ImageVector, title: String, detail: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(horizontal = 18.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
    Labels(title, detail, Modifier.weight(1f))
}

/** Có bản mới thì màn hình này che toàn bộ ứng dụng cho tới khi cài xong. */
@Composable
fun UpdateGate(state: UpdateState.Pending) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val release = state.release
    fun start() { scope.launch { Updater.downloadAndInstall(context.applicationContext) } }

    LaunchedEffect(release) { if (state is UpdateState.Available) Updater.downloadAndInstall(context.applicationContext) }
    LifecycleResumeEffect(state) {
        if (state is UpdateState.NeedPermission && context.packageManager.canRequestPackageInstalls()) start()
        onPauseOrDispose { }
    }
    BackHandler { }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.safeDrawingPadding().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.weight(1f).widthIn(max = 480.dp).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
                if (!isShort()) Developing(state, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 26.dp).size(250.dp, 178.dp).appear(0))
                Text("Đã có bản ${release.name}", Modifier.appear(1), style = MaterialTheme.typography.displaySmall)
                Spacer(Modifier.height(10.dp))
                Text("Cần cập nhật để dùng tiếp. Ảnh và cài đặt của bạn được giữ nguyên.", Modifier.appear(2), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (release.notes.isNotBlank()) {
                    Spacer(Modifier.height(22.dp))
                    Text("Có gì mới", Modifier.appear(3), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(4.dp))
                    Text(release.notes, Modifier.appear(3), style = MaterialTheme.typography.bodyMedium)
                }
            }
            AnimatedContent(state, contentKey = { it::class }, label = "update", transitionSpec = { (fadeIn(tween(240, 80)) + slideInVertically(settle()) { it / 5 }) togetherWith fadeOut(tween(120)) }, modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()) { s ->
                Column(Modifier.fillMaxWidth()) {
                    when (s) {
                        is UpdateState.Available, is UpdateState.Downloading -> {
                            val value = (s as? UpdateState.Downloading)?.progress ?: 0f
                            RollingText("Đang tải ${(value * 100).toInt()} %", MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(12.dp))
                            WaveProgress(value, Modifier.fillMaxWidth())
                        }
                        is UpdateState.NeedPermission -> {
                            Text("Máy đang chặn ứng dụng tự cài bản mới. Mở cài đặt, bật Cho phép từ nguồn này rồi quay lại đây.", style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.height(14.dp))
                            BigButton("Mở cài đặt", { context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri())) }, Modifier.fillMaxWidth())
                        }
                        is UpdateState.Installing -> {
                            Text("Đang cài. Ứng dụng sẽ tự đóng khi xong, bạn mở lại là dùng được ngay.", style = MaterialTheme.typography.bodyLarge)
                            Spacer(Modifier.height(14.dp))
                            WaveProgress(null, Modifier.fillMaxWidth())
                        }
                        is UpdateState.Failed -> {
                            Text(s.message, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
                            Spacer(Modifier.height(14.dp))
                            BigButton("Thử lại", ::start, Modifier.fillMaxWidth())
                            TextButton({ openLink(context, Updater.RELEASES_URL) }, Modifier.align(Alignment.CenterHorizontally)) { Text("Tải từ trang GitHub") }
                        }
                    }
                }
            }
        }
    }
}

/** Bản mới hiện dần như tấm ảnh đang rửa: tải tới đâu, màu lên tới đó. */
@Composable
private fun Developing(state: UpdateState.Pending, modifier: Modifier) {
    val target = when (state) { is UpdateState.Downloading -> state.progress; is UpdateState.Available -> 0f; else -> 1f }
    val done = animateFloatAsState(target, spring(1f, 90f), label = "developing")
    val time = remember { Daytime.now() }
    val paper = MaterialTheme.colorScheme.surface
    val blank = MaterialTheme.colorScheme.surfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    Canvas(modifier.rotate(-3f)) {
        val edge = 9.dp.toPx()
        drawRoundRect(paper, cornerRadius = CornerRadius(18.dp.toPx()))
        clipPath(Path().apply { addRoundRect(RoundRect(Rect(edge, edge, size.width - edge, size.height - edge), CornerRadius(11.dp.toPx()))) }) {
            drawRect(blank)
            val y = lerp(size.height - edge, edge, done.value)
            clipRect(top = y) { drawLandscape(edge, edge, size.width - edge * 2, size.height - edge * 2, time, rise = done.value) }
            if (done.value in 0.001f..0.995f) drawLine(accent, Offset(0f, y), Offset(size.width, y), 2.5.dp.toPx())
        }
    }
}
