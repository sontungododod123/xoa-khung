package com.xoakhung.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore.Images.Media
import android.util.Log
import android.util.Size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateSetOf
import androidx.compose.runtime.setValue
import com.xoakhung.app.core.FrameDetector
import com.xoakhung.app.core.Insets
import com.xoakhung.app.core.Side
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Ảnh có khung tìm thấy trong thư viện. [size] và [insets] tính trên ảnh hiển thị đúng chiều; lúc lưu app sẽ đo lại. */
class Framed(val id: Long, val size: Size, val insets: Insets) {
    val uri = uriOf(id)
}

private fun uriOf(id: Long) = ContentUris.withAppendedId(Media.EXTERNAL_CONTENT_URI, id)

/** Tìm ảnh có khung trong cả thư viện. Kết quả được nhớ lại nên lần sau chỉ phải xem ảnh mới. */
class Library private constructor(private val context: Context) {
    enum class Access { None, Some, All }

    /** [own]: ảnh do app này lưu. */
    private class Row(val id: Long, val modified: Long, val degrees: Int, val own: Boolean)

    /**
     * [modified]: lúc sửa file lần cuối, 0 nếu không biết. Phải khớp thì mới đúng là ảnh này: chuyển sang máy khác thì số hiệu trỏ vào ảnh khác.
     * [insets] = null: đã xem, không có khung.
     * [done]: đã xóa khung rồi. [copy]: số hiệu bản sạch thay được ảnh gốc, 0 nếu không có.
     */
    private class Seen(val modified: Long, val size: Size?, val insets: Insets?, val done: Boolean = false, val copy: Long = 0)

    var access by mutableStateOf(readAccess()); private set
    /** (số ảnh đã xem, tổng số ảnh cần xem) khi đang quét. */
    var progress by mutableStateOf<Pair<Int, Int>?>(null); private set
    /** Đã quét xong ít nhất một lần từ lúc mở app. */
    var scanned by mutableStateOf(false); private set
    /** Ảnh có khung chưa xử lý, mới nhất đứng trước. */
    val framed = mutableStateListOf<Framed>()
    /** Ảnh gốc đã có bản sạch nằm trong máy, nên dọn đi được. */
    val spare = mutableStateSetOf<Uri>()

    private val resolver = context.contentResolver
    private val file = File(context.filesDir, "library.bin")
    private val seen = HashMap<Long, Seen>()
    private val scanning = Mutex()
    private val filing = Mutex()
    private var loaded = false

    private fun granted(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun readAccess() = when {
        Build.VERSION.SDK_INT < 33 -> if (granted(Manifest.permission.READ_EXTERNAL_STORAGE)) Access.All else Access.None
        granted(Manifest.permission.READ_MEDIA_IMAGES) -> Access.All
        Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> Access.Some
        else -> Access.None
    }

    /** Xem lại quyền hiện có; true nếu vừa đổi. */
    fun refreshAccess(): Boolean {
        val before = access
        access = readAccess()
        return access != before
    }

    /** Xem các ảnh chưa xem lần nào. Gọi trên luồng chính; gọi khi đang quét thì chờ rồi chỉ xem phần còn lại. */
    suspend fun scan() = scanning.withLock {
        if (access == Access.None) { framed.clear(); return@withLock }
        recall()
        val (own, rows) = withContext(Dispatchers.IO) { query() }.partition { it.own }
        val order = HashMap<Long, Int>(rows.size * 2)
        rows.forEachIndexed { i, row -> order[row.id] = i }
        // Chỉ thấy một phần thư viện thì ảnh vắng mặt chưa chắc đã bị xóa.
        if (access == Access.All) seen.keys.retainAll(order.keys)

        val (known, fresh) = rows.partition { row -> seen[row.id]?.let { it.modified == row.modified || it.done && it.modified == 0L } == true }
        fresh.forEach { seen -= it.id }
        val waiting = known.mapNotNull { row -> seen[row.id]?.let { framedFrom(row.id, it) } }
        if (waiting.map { it.id } != framed.map { it.id }) { framed.clear(); framed += waiting }
        val copies = own.mapTo(HashSet()) { it.id }
        spare.clear()
        spare += known.filter { row -> seen[row.id]?.let { it.modified == row.modified && it.copy in copies } == true }.map { uriOf(it.id) }
        if (fresh.isNotEmpty()) try {
            progress = 0 to fresh.size
            var count = 0
            inspectAll(fresh) { row, result ->
                if (seen[row.id]?.done == true) return@inspectAll // vừa được xóa khung trong lúc chờ tới lượt
                seen[row.id] = result
                progress = ++count to fresh.size
                if (count % 500 == 0) remember() // app có thể bị tắt giữa chừng
                framedFrom(row.id, result)?.let { new ->
                    val at = order.getValue(row.id)
                    val i = framed.indexOfFirst { order.getValue(it.id) > at }
                    if (i < 0) framed += new else framed.add(i, new)
                }
            }
        } finally {
            progress = null
            remember()
        }
        scanned = true
    }

    private fun framedFrom(id: Long, s: Seen) = if (s.done || s.insets == null || s.size == null) null else Framed(id, s.size, s.insets)

    /** Ảnh gốc của [saved] đã có bản sạch: không gợi ý nữa. */
    suspend fun finish(saved: PhotoStore.Saved) {
        val original = saved.original ?: return
        recall()
        val id = ContentUris.parseId(original)
        framed.removeAll { it.id == id }
        if (!saved.lossy) spare += original
        seen[id] = Seen(seen[id]?.modified ?: 0, null, null, done = true, copy = if (saved.lossy) 0 else ContentUris.parseId(saved.uri))
    }

    /** Đọc lại kết quả của những lần mở app trước. */
    private suspend fun recall() = filing.withLock {
        if (loaded) return@withLock
        seen += withContext(Dispatchers.IO) { load() }
        loaded = true
    }

    /** Ghi kết quả xuống máy, kể cả khi việc quét vừa bị ngắt giữa chừng. */
    suspend fun remember() = withContext(NonCancellable) {
        filing.withLock {
            val entries = if (loaded) seen.toMap() else return@withLock
            withContext(Dispatchers.IO) { save(entries) }
        }
    }

    private fun query(): List<Row> {
        val rows = ArrayList<Row>()
        resolver.query(
            Media.EXTERNAL_CONTENT_URI,
            arrayOf(Media._ID, Media.DATE_MODIFIED, Media.ORIENTATION, Media.RELATIVE_PATH, Media.MIME_TYPE),
            null, null, "${Media.DATE_ADDED} DESC, ${Media._ID} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val folder = c.getString(3).orEmpty()
                // Ảnh màn hình có thanh trên/dưới giống hệt khung.
                if ("screenshot" in folder.lowercase() || c.getString(4) == "image/gif") continue
                rows += Row(c.getLong(0), c.getLong(1), c.getInt(2), folder == "${PhotoStore.ALBUM}/")
            }
        }
        return rows
    }

    private suspend fun inspectAll(rows: List<Row>, onResult: suspend (Row, Seen) -> Unit) = coroutineScope {
        val queue = Channel<Row>(Channel.UNLIMITED).apply { rows.forEach { trySend(it) }; close() }
        val results = Channel<Pair<Row, Seen>>(Channel.UNLIMITED)
        val workers = List((Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)) {
            launch(Dispatchers.IO) { for (row in queue) results.send(row to inspect(row)) }
        }
        launch { workers.joinAll(); results.close() }
        for ((row, result) in results) onResult(row, result)
    }

    private fun inspect(row: Row): Seen {
        val none = Seen(row.modified, null, null)
        try {
            val (raster, size) = resolver.openFileDescriptor(uriOf(row.id), "r")?.use { decodeSmall(it.fileDescriptor, row.degrees, SCAN_SIZE) } ?: return none
            val frame = FrameDetector.detect(raster)
            val worthIt = Side.entries.any { frame.insets[it] * 100 >= min(raster.width, raster.height) }
            if (!frame.sure || !worthIt || !FrameDetector.holdsPhoto(raster, frame.insets)) return none
            val k = size.width.toFloat() / raster.width
            return Seen(row.modified, size, Side.entries.fold(Insets()) { all, side -> all.with(side, (frame.insets[side] * k).toInt()) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) { // ảnh hỏng hoặc vừa bị xóa
            Log.w("XoaKhung", "Bỏ qua ảnh ${row.id}", e)
        } catch (e: OutOfMemoryError) {
            Log.w("XoaKhung", "Hết bộ nhớ ở ảnh ${row.id}", e)
        }
        return none
    }

    private fun save(entries: Map<Long, Seen>) {
        val temp = File(file.path + ".new")
        runCatching {
            DataOutputStream(temp.outputStream().buffered()).use { out ->
                out.writeInt(FORMAT)
                out.writeInt(entries.size)
                for ((id, s) in entries) {
                    out.writeLong(id); out.writeLong(s.modified); out.writeBoolean(s.done); out.writeLong(s.copy)
                    val i = s.insets
                    out.writeInt(s.size?.width ?: 0); out.writeInt(s.size?.height ?: 0)
                    for (side in Side.entries) out.writeInt(i?.get(side) ?: 0)
                }
            }
            temp.renameTo(file)
        }.onFailure { Log.w("XoaKhung", "Không nhớ được kết quả quét", it) }
    }

    private fun load(): Map<Long, Seen> {
        val entries = HashMap<Long, Seen>()
        try {
            DataInputStream(file.inputStream().buffered()).use { from ->
                val current = from.readInt() == FORMAT
                repeat(from.readInt()) {
                    val id = from.readLong()
                    val modified = from.readLong()
                    val done = from.readBoolean()
                    val copy = from.readLong()
                    val size = Size(from.readInt(), from.readInt())
                    val insets = Insets(from.readInt(), from.readInt(), from.readInt(), from.readInt())
                    // Bộ dò đã đổi thì xem lại từ đầu, nhưng vẫn nhớ ảnh nào đã xử lý.
                    if (current || done) entries[id] = Seen(modified, size.takeIf { it.width > 0 }, insets.takeIf { !it.isEmpty }, done, copy)
                }
            }
        } catch (_: IOException) { // chưa có file, hoặc file dở dang: quét lại phần thiếu
        }
        return entries
    }

    companion object {
        /** Tăng số này mỗi khi bộ dò khung thay đổi. */
        private const val FORMAT = 2
        private const val SCAN_SIZE = 1200

        /** Xin kèm quyền đọc vị trí để ảnh lưu ra còn đủ nơi chụp. */
        val PERMISSIONS = when {
            Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED, Manifest.permission.ACCESS_MEDIA_LOCATION)
            Build.VERSION.SDK_INT == 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.ACCESS_MEDIA_LOCATION)
            else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.ACCESS_MEDIA_LOCATION)
        }

        @SuppressLint("StaticFieldLeak") // giữ applicationContext, sống cùng tiến trình
        private var instance: Library? = null
        @Synchronized fun get(context: Context) = instance ?: Library(context.applicationContext).also { instance = it }
    }
}
