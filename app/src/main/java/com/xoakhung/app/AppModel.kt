package com.xoakhung.app

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.xoakhung.app.core.Insets
import com.xoakhung.app.core.Side
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Mỗi ảnh mở trong trình chỉnh được chép vào bộ nhớ đệm nên phải có giới hạn. Quét cả máy thì không giới hạn. */
const val MAX_PHOTOS = 50

enum class Screen { Welcome, Home, Scan, Editor, Settings }
enum class ThemeMode { System, Light, Dark }

class PhotoItem(val uri: Uri) {
    val id = ids.incrementAndGet()
    var photo by mutableStateOf<Photo?>(null)
    var failed by mutableStateOf(false)
    var insets by mutableStateOf(Insets())
    var adjusted = false
    /** Đã chạy hiệu ứng cắt khung lần đầu chưa. */
    var revealed by mutableStateOf(false)

    private companion object { val ids = AtomicLong() }
}

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var theme by mutableStateOf(ThemeMode.entries[prefs.getInt("theme", 0)]); private set
    var output by mutableStateOf(Output.entries[prefs.getInt("output", 0)]); private set
    var keepMetadata by mutableStateOf(prefs.getBoolean("metadata", true)); private set
    /** Đã hỏi xin xem thư viện ảnh mà chưa được cho xem hết. */
    var refused
        get() = prefs.getBoolean("refused", false)
        set(value) = prefs.edit { putBoolean("refused", value) }

    /** Đã xem màn giới thiệu, đã thấy mẹo nhấn giữ để so ảnh. */
    var welcomed
        get() = prefs.getBoolean("welcomed", false)
        set(value) = prefs.edit { putBoolean("welcomed", value) }
    var hinted
        get() = prefs.getBoolean("hinted", false)
        set(value) = prefs.edit { putBoolean("hinted", value) }

    fun set(value: ThemeMode) { theme = value; prefs.edit { putInt("theme", value.ordinal) } }
    fun set(value: Output) { output = value; prefs.edit { putInt("output", value.ordinal) } }
    fun keepMetadata(value: Boolean) { keepMetadata = value; prefs.edit { putBoolean("metadata", value) } }
}

class AppModel(app: Application) : AndroidViewModel(app) {
    val store = PhotoStore.get(app)
    val library = Library.get(app)
    val settings = Settings(app)

    var screen by mutableStateOf(if (settings.welcomed) Screen.Home else Screen.Welcome)
    /** Intro đang chạy; trang chủ chờ nó mở ra rồi mới xếp nội dung vào chỗ. */
    var opened by mutableStateOf(false)
    /** Trang chủ đã dàn cảnh lần đầu xong. */
    var greeted = false
    /** Màn hình đã mở trình chỉnh ảnh, để quay về đúng chỗ. */
    private var cameFrom = Screen.Home
    val items = mutableStateListOf<PhotoItem>()
    var current by mutableIntStateOf(0)
    var recent by mutableStateOf<List<Uri>>(emptyList()); private set
    var message by mutableStateOf<String?>(null)
    /** Ảnh tìm được khi quét mà người dùng bỏ chọn. */
    val skipped = mutableStateSetOf<Long>()

    // Mỗi lần chỉ giải mã một ảnh để không ngốn RAM khi chọn cả loạt.
    private val decoding = Dispatchers.IO.limitedParallelism(1)
    private var lastCheck = 0L
    private var scanJob: Job? = null

    init { refreshRecent() }

    fun refreshRecent() {
        viewModelScope.launch { recent = withContext(Dispatchers.IO) { runCatching { store.recent() }.getOrDefault(emptyList()) } }
    }

    fun checkUpdate(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && lastCheck != 0L && now - lastCheck < 10 * 60_000) return
        lastCheck = now
        viewModelScope.launch { Updater.check() }
    }

    /** Tìm ảnh có khung trong máy; chỉ xem ảnh mới kể từ lần trước. */
    fun scan() {
        if (Saver.isRunning) return
        // Vừa được cấp thêm quyền thì xếp hàng quét tiếp, còn không thì lần quét đang chạy là đủ.
        if (library.refreshAccess() || scanJob?.isActive != true) scanJob = viewModelScope.launch { library.scan() }
    }

    fun toggle(id: Long) { if (!skipped.remove(id)) skipped += id }

    fun selected() = library.framed.filter { it.id !in skipped }

    fun cleanSelected() = start(selected().map { SaveTask(it.uri, it.insets) })

    private fun start(tasks: List<SaveTask>) {
        if (Saver.isRunning) { message = "Đang xóa khung loạt ảnh trước. Chờ xong rồi bấm lại nhé."; return }
        Saver.dismiss()
        Saver.start(getApplication(), tasks, settings.output, settings.keepMetadata)
    }

    fun add(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val room = if (screen == Screen.Editor) MAX_PHOTOS - items.size else MAX_PHOTOS
        if (uris.size > room) message = "Mỗi lần mở tối đa $MAX_PHOTOS ảnh, phần còn lại chưa được thêm."
        val fresh = uris.take(room).map(::PhotoItem)
        if (fresh.isEmpty()) return
        if (screen != Screen.Editor) {
            items.clear()
            current = 0
            cameFrom = if (screen == Screen.Scan) Screen.Scan else Screen.Home
        } else current = items.size
        items += fresh
        screen = Screen.Editor
        for (item in fresh) viewModelScope.launch(decoding) {
            if (item !in items) return@launch
            val photo = attempt("đọc ${item.uri}") { store.import(item.uri) }
            withContext(Dispatchers.Main) {
                if (photo == null) item.failed = true else { item.insets = photo.detected; item.photo = photo }
            }
        }
    }

    /** Ảnh do ứng dụng khác chia sẻ sang. */
    fun addShared(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (Saver.isRunning) Saver.hidden = true else finishSaving()
        add(uris)
    }

    fun remove(item: PhotoItem) {
        items.remove(item)
        item.photo?.let(store::discard)
        if (items.isEmpty()) closeEditor() else current = current.coerceAtMost(items.lastIndex)
    }

    fun closeEditor() {
        val closing = items.toList()
        screen = cameFrom
        refreshRecent()
        viewModelScope.launch {
            delay(600) // ảnh còn đang bay về chỗ cũ, dọn ngay thì nó biến mất giữa đường
            if (screen != Screen.Editor) items -= closing.toSet()
            closing.forEach { it.photo?.let(store::discard) }
        }
    }

    fun adjust(item: PhotoItem, insets: Insets) {
        item.insets = insets
        item.adjusted = true
    }

    /** Thả tay gần ranh giới thật thì hút vào đúng pixel. [onSnapped] để rung nhẹ. */
    fun snap(item: PhotoItem, side: Side, onSnapped: () -> Unit) {
        val photo = item.photo ?: return
        val at = item.insets
        viewModelScope.launch {
            val edge = withContext(decoding) { runCatching { store.snap(photo, at, side) }.getOrNull() } ?: return@launch
            if (item.insets == at && edge != at[side]) { item.insets = at.with(side, edge); onSnapped() }
        }
    }

    fun sameSize(item: PhotoItem): List<PhotoItem> {
        val p = item.photo ?: return emptyList()
        return items.filter { it !== item && it.photo?.width == p.width && it.photo?.height == p.height }
    }

    fun applyToSameSize(item: PhotoItem) {
        val others = sameSize(item)
        others.forEach { adjust(it, item.insets) }
        message = "Đã áp dụng cho ${others.size} ảnh cùng cỡ"
    }

    fun ready() = items.filter { it.photo != null && !it.insets.isEmpty }

    fun save() = start(ready().map { SaveTask(it.uri, it.insets, it.photo) })

    /** Thu bảng tiến độ lại để làm việc khác. */
    fun saveInBackground() {
        if (!Saver.isRunning) return // vừa xong đúng lúc bấm: cứ để bảng kết quả hiện ra
        Saver.hidden = true
        if (screen == Screen.Editor) screen = Screen.Home
    }

    fun finishSaving() {
        val done = Saver.state as? SaveState.Done ?: return
        val sources = done.saved.map { it.source }.toSet()
        Saver.dismiss()
        items.removeAll { it.uri in sources }
        current = current.coerceIn(0, items.lastIndex.coerceAtLeast(0))
        refreshRecent()
        // Ảnh chưa lưu được thì mở lại để thử lần nữa.
        if (items.isNotEmpty()) screen = Screen.Editor else if (screen == Screen.Editor) closeEditor()
    }

    /** Ảnh gốc của các ảnh vừa lưu mà giờ dọn đi được. */
    fun originals(done: SaveState.Done) = done.saved.mapNotNull { it.original }.filter { it in library.spare }.distinct()

    /** Các ảnh gốc đang chờ người dùng trả lời hộp thoại thùng rác của hệ thống. */
    var trashing = emptyList<Uri>()

    fun trashed() {
        library.spare -= trashing.toSet()
        message = "Đã chuyển ${trashing.size} ảnh gốc vào thùng rác. Khôi phục được trong 30 ngày."
    }

    fun saveApk(then: (Uri) -> Unit = { message = "Đã lưu file APK vào thư mục Download" }) {
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) { runCatching { store.saveApk() }.getOrNull() }
            if (uri == null) message = "Không lưu được file APK. Kiểm tra dung lượng máy rồi thử lại." else then(uri)
        }
    }
}
