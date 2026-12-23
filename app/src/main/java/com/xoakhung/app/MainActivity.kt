package com.xoakhung.app

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia.ImageOnly
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import com.xoakhung.app.ui.AppTheme
import com.xoakhung.app.ui.EditorScreen
import com.xoakhung.app.ui.HomeScreen
import com.xoakhung.app.ui.SaveOverlay
import com.xoakhung.app.ui.ScanScreen
import com.xoakhung.app.ui.SettingsScreen
import com.xoakhung.app.ui.UpdateGate
import com.xoakhung.app.ui.isDark

/** Hệ thống từ chối yêu cầu quá dài; phần còn lại vẫn hiện nút để dọn tiếp. */
private const val TRASH_LIMIT = 500

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) openShared(intent)
        setContent {
            val dark = isDark(model.settings.theme)
            LaunchedEffect(dark) {
                val clear = Color.Transparent.toArgb()
                val style = SystemBarStyle.auto(clear, clear) { dark }
                enableEdgeToEdge(style, style)
            }
            AppTheme(model.settings.theme) { App(model) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        openShared(intent)
    }

    override fun onStart() {
        super.onStart()
        visible = true
        // Đã vào app thì khỏi cần thông báo kết quả nữa, hiện thẳng bảng kết quả.
        getSystemService(NotificationManager::class.java).cancelAll()
        if (Saver.state is SaveState.Done) Saver.hidden = false
        model.checkUpdate()
        model.scan()
    }

    override fun onStop() {
        visible = false
        super.onStop()
    }

    /** Ảnh gửi sang bằng nút Chia sẻ của ứng dụng khác. */
    private fun openShared(intent: Intent) {
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> return
        }
        model.addShared(uris.filter { it.scheme == "content" })
    }

    companion object {
        /** Người dùng đang nhìn vào app, nên không cần báo kết quả qua thông báo. */
        var visible = false; private set
    }
}

@Composable
private fun App(model: AppModel) {
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS), model::add)
    val files = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), model::add)
    val pickPhotos = { gallery.launch(PickVisualMediaRequest(ImageOnly)) }
    val context = LocalContext.current
    val activity = LocalActivity.current
    val openAppSettings = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())) }
    val askLibrary = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        model.scan()
        if (model.library.access != Library.Access.All) model.settings.refused = true
    }
    val allowLibrary = {
        // Từ chối hai lần (chỉ cho xem vài ảnh cũng tính) thì hệ thống không hỏi lại nữa, phải bật trong cài đặt của máy.
        if (model.settings.refused && activity?.shouldShowRequestPermissionRationale(Library.PERMISSIONS.first()) == false) openAppSettings()
        else askLibrary.launch(Library.PERMISSIONS)
    }
    val openScan = { model.screen = Screen.Scan; model.scan() }
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { model.saveInBackground() }
    val runInBackground = {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else model.saveInBackground()
    }
    val askTrash = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK) model.trashed()
    }
    // Chỉ Android 11 trở lên mới có thùng rác chung. Hệ thống hỏi lại người dùng rồi mới chuyển ảnh đi.
    val trash = if (Build.VERSION.SDK_INT < 30) null else { originals: Collection<Uri> ->
        model.trashing = originals.take(TRASH_LIMIT)
        askTrash.launch(IntentSenderRequest.Builder(MediaStore.createTrashRequest(context.contentResolver, model.trashing, true)).build())
    }
    val snackbar = remember { SnackbarHostState() }
    val news = (Saver.state as? SaveState.Done)?.takeIf { Saver.hidden }
    LaunchedEffect(news) {
        if (news != null && snackbar.showSnackbar("Đã xóa khung ${news.saved.size} ảnh", "Xem") == SnackbarResult.ActionPerformed) Saver.hidden = false
    }
    LaunchedEffect(model.message) {
        model.message?.let { snackbar.showSnackbar(it); model.message = null }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box {
            AnimatedContent(
                model.screen, label = "screen",
                transitionSpec = {
                    val t = tween<Float>(260)
                    when {
                        targetState == Screen.Settings || initialState == Screen.Home && targetState == Screen.Scan -> (slideInHorizontally(tween(320)) { it / 5 } + fadeIn(t)) togetherWith fadeOut(tween(160))
                        initialState == Screen.Settings || initialState == Screen.Scan && targetState == Screen.Home -> fadeIn(t) togetherWith (slideOutHorizontally(tween(280)) { it / 5 } + fadeOut(tween(200)))
                        targetState == Screen.Editor -> (slideInVertically(tween(360)) { it / 8 } + fadeIn(t)) togetherWith fadeOut(tween(160))
                        else -> fadeIn(t) togetherWith (slideOutVertically(tween(280)) { it / 8 } + fadeOut(tween(200)))
                    }
                },
            ) { screen ->
                when (screen) {
                    Screen.Home -> HomeScreen(model, pickPhotos, { files.launch(arrayOf("image/*")) }, openScan)
                    Screen.Scan -> ScanScreen(model, allowLibrary, pickPhotos, trash)
                    Screen.Editor -> EditorScreen(model, addMore = pickPhotos)
                    Screen.Settings -> SettingsScreen(model)
                }
            }
            SaveOverlay(model, runInBackground, trash)
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding()) { Snackbar(it, shape = RoundedCornerShape(18.dp)) }

            // Đang chỉnh ảnh hoặc đang lưu dở thì chờ xong việc rồi mới bắt cập nhật.
            val update = Updater.state as? UpdateState.Pending
            AnimatedVisibility(update != null && model.screen != Screen.Editor && Saver.state == null, enter = fadeIn(), exit = fadeOut()) {
                update?.let { UpdateGate(it) }
            }
        }
    }
}
