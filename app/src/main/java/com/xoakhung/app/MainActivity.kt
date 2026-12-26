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
import androidx.activity.compose.PredictiveBackHandler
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
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.SeekableTransitionState
import androidx.compose.animation.core.rememberTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import com.xoakhung.app.ui.AppTheme
import com.xoakhung.app.ui.Arrive
import com.xoakhung.app.ui.EditorScreen
import com.xoakhung.app.ui.HomeScreen
import com.xoakhung.app.ui.Intro
import com.xoakhung.app.ui.LocalScreenScope
import com.xoakhung.app.ui.LocalShared
import com.xoakhung.app.ui.LocalThemeReveal
import com.xoakhung.app.ui.SaveOverlay
import com.xoakhung.app.ui.ScanScreen
import com.xoakhung.app.ui.SettingsScreen
import com.xoakhung.app.ui.ThemeReveal
import com.xoakhung.app.ui.UpdateGate
import com.xoakhung.app.ui.WelcomeScreen
import com.xoakhung.app.ui.isDark
import com.xoakhung.app.ui.settle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Hệ thống từ chối yêu cầu quá dài; phần còn lại vẫn hiện nút để dọn tiếp. */
private const val TRASH_LIMIT = 500

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setBackgroundDrawableResource(R.color.window) // ảnh nền khởi động chỉ cần cho tới lúc này
        if (savedInstanceState == null) openShared(intent)
        // Intro chỉ dành cho lúc mở app từ biểu tượng; ảnh chia sẻ sang thì vào việc luôn.
        val intro = savedInstanceState == null && intent.action == Intent.ACTION_MAIN && !model.opened
        if (intro && Build.VERSION.SDK_INT >= 31) splashScreen.setOnExitAnimationListener { it.remove() } // intro nối tiếp ngay, không cần hiệu ứng tắt của hệ thống
        if (!intro) model.opened = true
        enableEdgeToEdge(if (intro) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT) else SystemBarStyle.auto(0, 0))
        setContent {
            val dark = isDark(model.settings.theme)
            val darkBehind = dark || !model.opened // nền của intro đậm màu ở cả hai giao diện
            LaunchedEffect(darkBehind) {
                val clear = Color.Transparent.toArgb()
                val style = SystemBarStyle.auto(clear, clear) { darkBehind }
                enableEdgeToEdge(style, style)
            }
            AppTheme(model.settings.theme) { App(model, intro) }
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
private fun App(model: AppModel, withIntro: Boolean) {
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

    // Vuốt từ mép để lùi: màn hình đi theo ngón tay, thả ra giữa chừng thì trả về chỗ cũ.
    val scope = rememberCoroutineScope()
    val seek = remember { SeekableTransitionState(model.screen) }
    val kept = rememberSaveableStateHolder() // mở ảnh xem rồi quay lại thì lưới vẫn ở chỗ đang cuộn
    LaunchedEffect(model.screen) {
        seek.animateTo(model.screen)
        if (model.screen == Screen.Home) for (left in Screen.entries) if (left != Screen.Home) kept.removeState(left)
    }
    PredictiveBackHandler(model.screen == Screen.Scan || model.screen == Screen.Settings) { drag ->
        try {
            drag.collect { seek.seekTo(it.progress * 0.7f, Screen.Home) }
            model.screen = Screen.Home
        } catch (e: CancellationException) {
            scope.launch { seek.animateTo(model.screen) }
            throw e
        }
    }
    var intro by rememberSaveable { mutableStateOf(withIntro) }
    // Khung hình đầu tiên chỉ có intro nên app hiện lên nhanh; trang chủ dựng ngay sau đó, lúc intro còn đứng yên.
    var built by remember { mutableStateOf(!intro) }
    val reveal = remember { activity?.let { ThemeReveal(it.window) } }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box {
            if (built) SharedTransitionLayout {
                rememberTransition(seek, label = "screen").AnimatedContent(transitionSpec = { between(initialState, targetState) }) { screen ->
                    CompositionLocalProvider(LocalShared provides this@SharedTransitionLayout, LocalScreenScope provides this, LocalThemeReveal provides reveal) {
                        kept.SaveableStateProvider(screen) { when (screen) {
                            Screen.Welcome -> WelcomeScreen(model.opened) { model.settings.welcomed = true; model.screen = Screen.Home }
                            Screen.Home -> HomeScreen(model, pickPhotos, { files.launch(arrayOf("image/*")) }, openScan)
                            Screen.Scan -> ScanScreen(model, allowLibrary, pickPhotos, trash)
                            Screen.Editor -> EditorScreen(model, addMore = pickPhotos)
                            Screen.Settings -> SettingsScreen(model)
                        } }
                    }
                }
            }
            SaveOverlay(model, runInBackground, trash)
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).safeDrawingPadding()) { Snackbar(it, shape = RoundedCornerShape(18.dp)) }

            // Đang chỉnh ảnh hoặc đang lưu dở thì chờ xong việc rồi mới bắt cập nhật.
            val update = Updater.state as? UpdateState.Pending
            AnimatedVisibility(
                update != null && !intro && model.screen != Screen.Editor && Saver.state == null,
                enter = fadeIn() + slideInVertically(settle()) { it / 6 }, exit = fadeOut() + slideOutVertically { it / 6 },
            ) { update?.let { UpdateGate(it) } }
            reveal?.Layer()
            if (intro) Intro(onShown = { built = true }, onOpen = { model.opened = true }, onEnd = { intro = false })
        }
    }
}

/** Vào sâu thì màn hình mới lướt tới còn màn cũ lùi ra sau; quay ra thì ngược lại. */
private fun between(from: Screen, to: Screen): ContentTransform {
    val back = to == Screen.Home && from != Screen.Welcome || from == Screen.Editor || to == Screen.Welcome
    val move = tween<IntOffset>(420, easing = Arrive)
    return when {
        // Ảnh tự bay sang chỗ mới nên hai màn hình chỉ cần mờ đổi.
        from == Screen.Scan && to == Screen.Editor || from == Screen.Editor -> fadeIn(tween(260, 60)) togetherWith fadeOut(tween(220))
        to == Screen.Editor || from == Screen.Welcome -> (slideInVertically(move) { it / 7 } + fadeIn(tween(280))) togetherWith (scaleOut(tween(420), 0.94f) + fadeOut(tween(180)))
        back -> (scaleIn(tween(420, easing = Arrive), 0.94f) + fadeIn(tween(240, 60))) togetherWith (slideOutHorizontally(tween(320)) { it / 4 } + scaleOut(tween(320), 0.94f) + fadeOut(tween(260)))
        else -> (slideInHorizontally(move) { it / 4 } + fadeIn(tween(260))) togetherWith (slideOutHorizontally(tween(420, easing = Arrive)) { -it / 10 } + fadeOut(tween(200)))
    }.apply { targetContentZIndex = if (back) -1f else 1f }
}
