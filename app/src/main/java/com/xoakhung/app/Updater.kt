package com.xoakhung.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

data class Release(val code: Int, val name: String, val notes: String, val apkUrl: String, val sha256: String, val size: Long)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data object CheckFailed : UpdateState

    /** Đã có bản mới: từ đây app bắt buộc cập nhật. */
    sealed interface Pending : UpdateState { val release: Release }
    data class Available(override val release: Release) : Pending
    data class Downloading(override val release: Release, val progress: Float) : Pending
    data class NeedPermission(override val release: Release) : Pending
    data class Installing(override val release: Release) : Pending
    data class Failed(override val release: Release, val message: String) : Pending
}

/** Cập nhật OTA từ GitHub Releases. Android chỉ cho cài đè khi APK mới cùng chữ ký với bản đang dùng. */
object Updater {
    const val REPO_URL = "https://github.com/${BuildConfig.GITHUB_REPO}"
    const val RELEASES_URL = "$REPO_URL/releases/latest"

    var state by mutableStateOf<UpdateState>(UpdateState.Idle)

    suspend fun check() {
        if (state is UpdateState.Pending || state == UpdateState.Checking) return
        state = UpdateState.Checking
        state = withContext(Dispatchers.IO) {
            try {
                val latest = fetchLatest()
                if (latest.code > BuildConfig.VERSION_CODE) UpdateState.Available(latest) else UpdateState.UpToDate
            } catch (_: IOException) {
                UpdateState.CheckFailed
            } catch (_: JSONException) {
                UpdateState.CheckFailed
            }
        }
    }

    suspend fun downloadAndInstall(context: Context) {
        val release = (state as? UpdateState.Pending)?.release ?: return
        if (!context.packageManager.canRequestPackageInstalls()) {
            state = UpdateState.NeedPermission(release)
            return
        }
        try {
            state = UpdateState.Downloading(release, 0f)
            val apk = withContext(Dispatchers.IO) { download(context, release) }
            state = UpdateState.Installing(release)
            withContext(Dispatchers.IO) { install(context, apk) }
        } catch (e: IOException) {
            state = UpdateState.Failed(release, e.message?.takeIf { e is Problem } ?: "Mất kết nối khi tải bản mới. Kiểm tra mạng rồi thử lại.")
        }
    }

    private class Problem(message: String) : IOException(message)

    private fun open(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000
        readTimeout = 20_000
        useCaches = false
        if (responseCode != 200) { disconnect(); throw IOException("HTTP $responseCode") }
    }

    private fun fetchLatest(): Release {
        val json = JSONObject(open("$RELEASES_URL/download/version.json").inputStream.use { it.reader().readText() })
        val url = json.getString("apk")
        if (!url.startsWith("$REPO_URL/")) throw IOException("Địa chỉ tải không thuộc kho của ứng dụng")
        return Release(json.getInt("code"), json.getString("name"), json.getString("notes"), url, json.getString("sha256"), json.getLong("size"))
    }

    private suspend fun download(context: Context, release: Release): File {
        val file = File(context.cacheDir, "update.apk")
        val digest = MessageDigest.getInstance("SHA-256")
        open(release.apkUrl).inputStream.use { input ->
            file.outputStream().use { out ->
                val buffer = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    kotlin.coroutines.coroutineContext.ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    digest.update(buffer, 0, n)
                    done += n
                    state = UpdateState.Downloading(release, (done.toFloat() / release.size).coerceIn(0f, 1f))
                }
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (!actual.equals(release.sha256, ignoreCase = true)) {
            file.delete()
            throw Problem("File tải về bị lỗi. Bấm thử lại để tải lại từ đầu.")
        }
        return file
    }

    private fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            // Android 12 trở lên: ứng dụng tự cập nhật chính nó thì không cần bấm xác nhận.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("app.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val callback = PendingIntent.getBroadcast(
                context, id, Intent(context, InstallReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or mutable,
            )
            session.commit(callback.intentSender)
        }
    }

    internal fun onInstallStatus(context: Context, intent: Intent) {
        val release = (state as? UpdateState.Pending)?.release ?: return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            else -> state = UpdateState.Failed(
                release,
                when (status) {
                    PackageInstaller.STATUS_FAILURE_ABORTED -> "Bản mới chưa được cài. Bấm thử lại, rồi chọn Cập nhật, hoặc Quét ứng dụng nếu Play Protect hỏi."
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "Máy không đủ dung lượng. Xóa bớt dữ liệu rồi thử lại."
                    PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                        "Bản mới không cài đè được lên bản này. Gỡ ứng dụng rồi cài lại từ trang GitHub."
                    else -> "Máy từ chối cài bản mới (mã $status). Thử lại hoặc tải từ trang GitHub."
                },
            )
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Updater.onInstallStatus(context, intent)
}
