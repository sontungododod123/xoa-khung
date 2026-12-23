package com.xoakhung.app

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.net.Uri
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.xoakhung.app.core.Insets
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Một ảnh cần xóa khung. [photo] = null: chưa nhập, tới lượt mới đọc; khi đó [insets] chỉ là ước lượng lúc quét. */
class SaveTask(val source: Uri, val insets: Insets, val photo: Photo? = null)

/** Ảnh vừa xử lý, để vẽ hiệu ứng cắt trong lúc chờ. */
class Snippet(val image: Bitmap, val width: Int, val height: Int, val insets: Insets)

sealed interface SaveState {
    class Running(val done: Int, val total: Int, val latest: Snippet?, val startedAt: Long) : SaveState
    class Done(val saved: List<PhotoStore.Saved>, val failed: Int, val stopped: Boolean) : SaveState
}

/** Lưu ảnh. Sống cùng tiến trình chứ không theo màn hình, nên rời app vẫn chạy tiếp. */
object Saver {
    var state by mutableStateOf<SaveState?>(null); private set
    /** Người dùng thu bảng tiến độ lại để làm việc khác. */
    var hidden by mutableStateOf(false)
    internal var onChange: (SaveState?) -> Unit = {}

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    val isRunning get() = state is SaveState.Running

    fun start(context: Context, tasks: List<SaveTask>, output: Output, keepMetadata: Boolean) {
        if (state != null || tasks.isEmpty()) return
        val store = PhotoStore.get(context)
        val library = Library.get(context)
        hidden = false
        update(SaveState.Running(0, tasks.size, null, SystemClock.elapsedRealtime()))
        // Vài ảnh thì xong ngay; nhiều hơn mới cần giữ máy thức và hiện thông báo.
        if (tasks.size > 3) context.startForegroundService(Intent(context, SaveService::class.java))
        val weak = context.getSystemService(ActivityManager::class.java).isLowRamDevice
        val lane = Dispatchers.IO.limitedParallelism(if (weak) 1 else 2)
        val saved = ArrayList<PhotoStore.Saved>()
        var failed = 0
        job = scope.launch {
            val stopped = try {
                coroutineScope {
                    for (task in tasks) launch(lane) {
                        var snippet: Snippet? = null
                        val result = attempt("lưu ${task.source}") { save(store, task, output, keepMetadata) { snippet = it } }
                        // File đã ghi xong thì phải tính vào kết quả, kể cả khi người dùng vừa bấm dừng.
                        withContext(NonCancellable + Dispatchers.Main) {
                            if (result == null) failed++ else { saved += result; library.finish(result) }
                            val now = state as SaveState.Running
                            update(SaveState.Running(now.done + 1, now.total, snippet ?: now.latest, now.startedAt))
                            if (now.done % 10 == 9) library.remember() // app có bị tắt ngang thì lần sau không làm lại từ đầu
                        }
                    }
                }
                false
            } catch (_: CancellationException) {
                true
            }
            withContext(NonCancellable) {
                library.remember()
                update(SaveState.Done(saved, failed, stopped))
            }
        }
    }

    private fun save(store: PhotoStore, task: SaveTask, output: Output, keepMetadata: Boolean, show: (Snippet) -> Unit): PhotoStore.Saved {
        val photo = task.photo ?: store.import(task.source)
        var saved: PhotoStore.Saved? = null
        try {
            val insets = when {
                task.photo != null -> task.insets
                photo.frame.sure -> photo.detected
                else -> store.refine(photo, task.insets)
            }
            show(Snippet(photo.thumbnail, photo.width, photo.height, insets))
            return store.save(task.source, photo, insets, output, keepMetadata).also { saved = it }
        } finally {
            // Ảnh của trình chỉnh mà lưu lỗi thì giữ lại để người dùng thử lần nữa.
            if (saved != null || task.photo == null) store.discard(photo)
        }
    }

    fun stop() { job?.cancel() }

    fun dismiss() {
        if (isRunning) return
        hidden = false
        update(null)
    }

    private fun update(next: SaveState?) { state = next; onChange(next) }
}

/** Chạy [block]; ảnh hỏng hay hết bộ nhớ chỉ làm hỏng đúng ảnh đó, trả về null. */
internal inline fun <T> attempt(what: String, block: () -> T): T? = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Log.w("XoaKhung", "Không $what được", e)
    null
} catch (e: OutOfMemoryError) {
    Log.w("XoaKhung", "Hết bộ nhớ khi $what", e)
    null
}

/** Giữ máy thức và hiện tiến độ trên thanh thông báo trong lúc [Saver] làm việc. */
class SaveService : Service() {
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private val awake by lazy { getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "XoaKhung:luu").apply { setReferenceCounted(false) } }
    private var shownAt = 0L

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) Saver.stop()
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Tiến độ xóa khung", NotificationManager.IMPORTANCE_LOW))
        startForeground(PROGRESS, progress(Saver.state as? SaveState.Running), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        Saver.onChange = ::show
        show(Saver.state)
        return START_NOT_STICKY
    }

    private fun show(state: SaveState?) {
        if (state is SaveState.Running) {
            val now = SystemClock.elapsedRealtime()
            if (now - shownAt < 500) return // hệ thống bỏ bớt thông báo nếu cập nhật quá dày
            shownAt = now
            awake.acquire(10 * 60_000L) // gia hạn theo từng ảnh, lỡ kẹt thì tự nhả
            notifications.notify(PROGRESS, progress(state))
            return
        }
        if (state is SaveState.Done && !MainActivity.visible) notifications.notify(
            RESULT,
            base().setContentTitle("Đã xóa khung ${state.saved.size} ảnh")
                .setContentText(if (state.failed > 0) "${state.failed} ảnh chưa lưu được. Bấm để xem." else "Ảnh nằm trong album XoaKhung.")
                .setAutoCancel(true).build(),
        )
        Saver.onChange = {}
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun base() = Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_monochrome)
        .setColor(getColor(R.color.accent))
        .setContentIntent(PendingIntent.getActivity(this, 0, packageManager.getLaunchIntentForPackage(packageName), PendingIntent.FLAG_IMMUTABLE))

    private fun progress(state: SaveState.Running?) = base()
        .setContentTitle(if (state == null) "Đang xóa khung" else "Đang xóa khung ${state.done} trên ${state.total} ảnh")
        .setProgress(state?.total ?: 0, state?.done ?: 0, state == null)
        .setOngoing(true).setOnlyAlertOnce(true)
        .addAction(Notification.Action.Builder(null, "Dừng", PendingIntent.getService(this, 1, Intent(this, SaveService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)).build())
        .build()

    /** Android 15 giới hạn 6 giờ mỗi ngày: dừng gọn thay vì để hệ thống làm sập app. */
    override fun onTimeout(startId: Int, fgsType: Int) = Saver.stop()

    override fun onDestroy() {
        if (awake.isHeld) awake.release()
        super.onDestroy()
    }

    private companion object {
        const val STOP = "stop"
        const val CHANNEL = "progress"
        const val PROGRESS = 1
        const val RESULT = 2
    }
}
