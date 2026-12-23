package com.xoakhung.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Size
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
import com.xoakhung.app.core.Frame
import com.xoakhung.app.core.FrameDetector
import com.xoakhung.app.core.Insets
import com.xoakhung.app.core.LosslessJpeg
import com.xoakhung.app.core.Raster
import com.xoakhung.app.core.Side
import java.io.File
import java.io.FileDescriptor
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

enum class Output { Auto, Png, Jpeg }

/** Cách phần ảnh giữ lại được ghi ra file. */
enum class SaveMethod { Untouched, Png, Jpeg }

/**
 * Cách ghi phần ảnh giữ lại. [rect] tính trên ảnh trong file.
 * [trimmed]: số pixel cắt sâu thêm ở mép trái/trên cho khớp lưới khối JPEG, nhờ đó khỏi nén lại.
 */
class Plan(val method: SaveMethod, val rect: Rect, val trimmed: Int = 0, val hdr: Boolean = false)

/** Ảnh đã nhập. [width] x [height] là kích thước khi hiển thị đúng chiều. */
class Photo(
    val file: File,
    val name: String,
    /** Thời điểm chụp hoặc sửa lần cuối, tính bằng mili giây; 0 nếu không rõ. */
    val time: Long,
    val orientation: Int,
    val width: Int,
    val height: Int,
    val thumbnail: Bitmap,
    val frame: Frame,
    /** Chỗ của ảnh gốc trong thư viện máy, null nếu ảnh đến từ nơi khác. */
    val original: Uri?,
    /** Có đoạn video ngắn đi kèm (ảnh động). */
    val hasVideo: Boolean,
    /** Lưới khối của JPEG (đầu tiên là lưới khớp cả lớp HDR), rỗng nếu không cắt nguyên gốc được. */
    private val grids: List<Grid>,
) {
    class Grid(val x: Int, val y: Int, val hdr: Boolean)

    /** Phần app tự cắt: khung, cộng thêm góc bo tròn nếu có. */
    val detected = frame.insets.deeper(frame.corner)
    val hasHdr = grids.any { it.hdr }

    private fun keptRect(i: Insets) = Rect(i.left, i.top, width - i.right, height - i.bottom)

    fun plan(insets: Insets, output: Output): Plan {
        val r = toStored(keptRect(insets), orientation, width, height)
        if (output != Output.Png) for (g in grids) {
            val x = (r.left + g.x - 1) / g.x * g.x
            val y = (r.top + g.y - 1) / g.y * g.y
            // Hy sinh tối đa 1% mỗi mép để khỏi nén lại, 2% để giữ được HDR; ảnh nhỏ thì PNG vẫn nhẹ nên khỏi cần.
            val share = if (g.hdr) 50 else 100
            if ((x - r.left) * share <= r.width() && (y - r.top) * share <= r.height()) {
                return Plan(SaveMethod.Untouched, Rect(x, y, r.right, r.bottom), max(x - r.left, y - r.top), g.hdr)
            }
        }
        return Plan(if (output == Output.Jpeg) SaveMethod.Jpeg else SaveMethod.Png, r)
    }

    /** Kích thước file lưu ra khi hiển thị đúng chiều. */
    fun sizeOf(plan: Plan) = plan.rect.run { if (orientation >= 5) height() to width() else width() to height() }
}

class PhotoStore private constructor(private val context: Context) {
    private val resolver = context.contentResolver
    private val inbox = File(context.cacheDir, "inbox").apply { deleteRecursively(); mkdirs() }

    /** Chép ảnh vào bộ nhớ đệm (ảnh trên mây chỉ phải tải một lần) rồi tìm khung. */
    fun import(uri: Uri): Photo {
        val file = File(inbox, UUID.randomUUID().toString())
        try {
            open(uri).use { from -> file.outputStream().use(from::copyTo) }
            return read(uri, file)
        } catch (e: Throwable) {
            file.delete()
            throw e
        }
    }

    /** Android tự xóa tọa độ khi app đọc ảnh, trừ khi app có quyền và xin đúng bản gốc. */
    private fun open(uri: Uri): InputStream {
        if (uri.authority == MediaStore.AUTHORITY && context.checkSelfPermission(Manifest.permission.ACCESS_MEDIA_LOCATION) == PackageManager.PERMISSION_GRANTED) {
            runCatching { resolver.openInputStream(MediaStore.setRequireOriginal(uri)) }.getOrNull()?.let { return it }
        }
        return resolver.openInputStream(uri) ?: throw IOException("Không mở được ảnh")
    }

    private fun read(uri: Uri, file: File): Photo {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0) throw IOException("Tệp này không phải ảnh")

        val orientation = runCatching {
            ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
        }.getOrDefault(1).takeIf { it in 1..8 } ?: 1
        val swap = orientation >= 5
        val width = if (swap) bounds.outHeight else bounds.outWidth
        val height = if (swap) bounds.outWidth else bounds.outHeight

        val small = decodeUpright(file, orientation, width, height, DETECT_SIZE)
        val frame = FrameDetector.locate(small.toRaster(), width, height, region(file, orientation, width, height))
        val jpeg = if (bounds.outMimeType == "image/jpeg") runCatching { LosslessJpeg.open(file.readBytes()) }.getOrNull() else null
        val grids = listOf(true, false).mapNotNull { hdr -> jpeg?.grid(hdr)?.let { (x, y) -> Photo.Grid(x, y, hdr) } }
        val thumbScale = THUMB_SIZE / max(small.width, small.height).toFloat()
        val thumb = if (thumbScale >= 1) small else small.scale(
            (small.width * thumbScale).roundToInt().coerceAtLeast(1), (small.height * thumbScale).roundToInt().coerceAtLeast(1),
        )
        val (name, time) = describe(uri)
        return Photo(file, name, time, orientation, width, height, thumb, frame, inLibrary(uri), jpeg?.hasVideo == true, grids)
    }

    /** Địa chỉ của ảnh trong thư viện máy, để nhớ ảnh đã xử lý và xin dọn bản gốc. */
    private fun inLibrary(uri: Uri): Uri? {
        val path = uri.pathSegments
        val id = when {
            uri.authority != MediaStore.AUTHORITY -> return runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull()?.takeIf { "images" in it.pathSegments }
            path.getOrNull(1) == "images" -> uri.lastPathSegment
            // Với ảnh nằm trên máy, trình chọn ảnh của Android dùng lại đúng số hiệu trong thư viện.
            path.first().startsWith("picker") && "com.android.providers.media.photopicker" in path -> uri.lastPathSegment
            else -> null
        }
        return id?.toLongOrNull()?.let { ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, it) }
    }

    fun preview(photo: Photo): Bitmap =
        decodeUpright(photo.file, photo.orientation, photo.width, photo.height, PREVIEW_SIZE)

    /** Cạnh rõ nhất quanh vị trí người dùng vừa thả tay, đo ở độ phân giải gốc. */
    fun snap(photo: Photo, insets: Insets, side: Side): Int? {
        val depth = if (side == Side.Left || side == Side.Right) photo.width else photo.height
        val radius = max(6, depth / 120)
        return FrameDetector.snap(photo.width, photo.height, insets, side, radius, region(photo.file, photo.orientation, photo.width, photo.height))
    }

    /** Khung ước lượng lúc quét ảnh nhỏ, đo lại ở độ phân giải gốc. */
    fun refine(photo: Photo, rough: Insets) =
        Side.entries.filter { rough[it] > 0 }.fold(rough) { all, side -> all.with(side, snap(photo, all, side) ?: all[side]) }

    /**
     * Ảnh đã lưu từ [source].
     * [original]: chỗ của ảnh gốc trong thư viện. [lossy]: bản này thiếu HDR hoặc đoạn video mà ảnh gốc có, nên đừng mời xóa ảnh gốc.
     */
    class Saved(val uri: Uri, val source: Uri, val original: Uri?, val method: SaveMethod, val hdr: Boolean, val lossy: Boolean)

    fun save(source: Uri, photo: Photo, insets: Insets, output: Output, keepMetadata: Boolean): Saved {
        fun saved(uri: Uri, method: SaveMethod, hdr: Boolean) =
            Saved(uri, source, photo.original, method, hdr, lossy = photo.hasVideo || photo.hasHdr && !hdr)
        var plan = photo.plan(insets, output)
        val base = photo.name.substringBeforeLast('.').take(80) + "_xoakhung"

        if (plan.method == SaveMethod.Untouched) {
            val r = plan.rect
            val bytes = try {
                LosslessJpeg.crop(photo.file.readBytes(), r.left, r.top, r.width(), r.height(), keepMetadata)
                    .takeIf { opensAs(it, r.width(), r.height()) }
            } catch (_: LosslessJpeg.Unsupported) {
                null
            } catch (_: OutOfMemoryError) {
                null
            }
            if (bytes != null) {
                val uri = publishImage("$base.jpg", "image/jpeg", photo.time) { it.write(bytes) }
                return saved(uri, plan.method, hdr = plan.hdr && LosslessJpeg.open(bytes).gainMap != null)
            }
            // JPEG lạ không cắt thẳng được: ghi lại từ pixel, khi đó không cần khớp lưới khối nữa.
            plan = Plan(if (output == Output.Jpeg) SaveMethod.Jpeg else SaveMethod.Png, photo.plan(insets, Output.Png).rect)
        }

        val png = plan.method == SaveMethod.Png
        val temp = File(inbox, "out-${UUID.randomUUID()}")
        try {
            val bitmap = decodeRegion(photo.file, plan.rect).upright(photo.orientation)
            val format = if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
            if (!temp.outputStream().use { bitmap.compress(format, 100, it) }) throw IOException("Không ghi được ảnh")
            if (keepMetadata) runCatching { copyExif(photo.file, temp, bitmap.width, bitmap.height) }
            val uri = publishImage(if (png) "$base.png" else "$base.jpg", if (png) "image/png" else "image/jpeg", photo.time) { out ->
                temp.inputStream().use { it.copyTo(out) }
            }
            return saved(uri, plan.method, hdr = false)
        } finally {
            temp.delete()
        }
    }

    fun discard(photo: Photo) { photo.file.delete() }

    /** Ảnh app đã lưu; app tự đọc được ảnh của mình nên không cần xin quyền. */
    fun recent(limit: Int = 12): List<Uri> {
        val images = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val found = ArrayList<Uri>()
        resolver.query(
            images, arrayOf(MediaStore.Images.Media._ID),
            "${MediaStore.Images.Media.RELATIVE_PATH} = ?", arrayOf("$ALBUM/"),
            "${MediaStore.Images.Media._ID} DESC",
        )?.use { c -> while (c.moveToNext() && found.size < limit) found += ContentUris.withAppendedId(images, c.getLong(0)) }
        return found
    }

    /** Lưu lại file APK đang cài vào Download; dùng lại file cũ nếu đã có. */
    fun saveApk(): Uri {
        val downloads = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val name = "XoaKhung-${BuildConfig.VERSION_NAME}.apk"
        val apk = File(context.applicationInfo.sourceDir)
        resolver.query(
            downloads, arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.SIZE),
            "${MediaStore.Downloads.DISPLAY_NAME} = ?", arrayOf(name), null,
        )?.use { c ->
            while (c.moveToNext()) if (c.getLong(1) == apk.length()) {
                val uri = ContentUris.withAppendedId(downloads, c.getLong(0))
                if (runCatching { resolver.openFileDescriptor(uri, "r")!!.close() }.isSuccess) return uri
            }
        }
        return publish(downloads, Environment.DIRECTORY_DOWNLOADS, name, APK_MIME) { out ->
            apk.inputStream().use { it.copyTo(out) }
        }
    }

    private fun publishImage(name: String, mime: String, time: Long, write: (OutputStream) -> Unit) =
        publish(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ALBUM, name, mime, time, write)

    private fun publish(collection: Uri, folder: String, name: String, mime: String, time: Long = 0, write: (OutputStream) -> Unit): Uri {
        val uri = resolver.insert(collection, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: throw IOException("Máy không cho tạo file mới")
        try {
            (resolver.openOutputStream(uri) ?: throw IOException("Không ghi được file")).use(write)
            // Ảnh không có ngày chụp bên trong thì thư viện xếp theo ngày sửa file, nên giữ ngày của ảnh gốc.
            if (time > 0) runCatching { File(row(uri).getValue(MediaStore.MediaColumns.DATA)).setLastModified(time) }
            resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
    }

    /** Mọi cột mà nơi giữ ảnh chịu cho biết. */
    private fun row(uri: Uri): Map<String, String> = resolver.query(uri, null, null, null, null)?.use { c ->
        if (!c.moveToFirst()) null
        else c.columnNames.indices.filter { c.getType(it) == Cursor.FIELD_TYPE_STRING || c.getType(it) == Cursor.FIELD_TYPE_INTEGER }.associate { c.getColumnName(it) to c.getString(it) }
    }.orEmpty()

    /** Tên và thời điểm của ảnh gốc. */
    private fun describe(uri: Uri): Pair<String, Long> {
        val row = runCatching { row(uri) }.getOrDefault(emptyMap())
        fun number(column: String) = row[column]?.toLongOrNull()?.takeIf { it > 0 }
        val time = number(MediaStore.MediaColumns.DATE_TAKEN) ?: number(MediaStore.MediaColumns.DATE_MODIFIED)?.times(1000)
            ?: number(DocumentsContract.Document.COLUMN_LAST_MODIFIED) ?: 0
        return (row[OpenableColumns.DISPLAY_NAME]?.takeIf { it.isNotBlank() } ?: "anh_${System.currentTimeMillis()}") to time
    }

    private fun opensAs(bytes: ByteArray, w: Int, h: Int): Boolean {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
        return o.outWidth == w && o.outHeight == h
    }

    companion object {
        @SuppressLint("StaticFieldLeak") // giữ applicationContext, sống cùng tiến trình
        private var instance: PhotoStore? = null

        /** Chỉ một kho cho cả tiến trình, vì lúc tạo nó dọn thư mục ảnh tạm. */
        @Synchronized fun get(context: Context) = instance ?: PhotoStore(context.applicationContext).also { instance = it }

        const val APK_MIME = "application/vnd.android.package-archive"
        val ALBUM = "${Environment.DIRECTORY_PICTURES}/XoaKhung"
        private const val DETECT_SIZE = 2400
        private const val PREVIEW_SIZE = 2400
        private const val THUMB_SIZE = 320f
    }
}

private fun Bitmap.toRaster(): Raster {
    val px = IntArray(width * height)
    getPixels(px, 0, width, 0, 0, width, height)
    return Raster(width, height, px)
}

private fun shrinkTo(target: Int, w: Int, h: Int) = BitmapFactory.Options().apply {
    inSampleSize = 1
    while (max(w, h) / inSampleSize > target) inSampleSize *= 2
}

private fun decodeUpright(file: File, orientation: Int, w: Int, h: Int, target: Int): Bitmap {
    val bitmap = BitmapFactory.decodeFile(file.path, shrinkTo(target, w, h)) ?: throw IOException("Không đọc được ảnh")
    return bitmap.upright(orientation)
}

/** Bản thu nhỏ để quét nhanh, kèm kích thước thật; cả hai đã xoay theo [degrees]. */
internal fun decodeSmall(from: FileDescriptor, degrees: Int, target: Int): Pair<Raster, Size>? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFileDescriptor(from, null, bounds)
    if (bounds.outWidth <= 0) return null
    val bitmap = BitmapFactory.decodeFileDescriptor(from, null, shrinkTo(target, bounds.outWidth, bounds.outHeight)) ?: return null
    val raster = bitmap.upright(when (degrees) { 90 -> 6; 180 -> 3; 270 -> 8; else -> 1 }).toRaster()
    return raster to if (degrees % 180 == 0) Size(bounds.outWidth, bounds.outHeight) else Size(bounds.outHeight, bounds.outWidth)
}

/** Đọc từng vùng của ảnh gốc, tọa độ tính trên ảnh đã xoay đúng chiều. */
private fun region(file: File, orientation: Int, w: Int, h: Int) = { l: Int, t: Int, r: Int, b: Int ->
    decodeRegion(file, toStored(Rect(l, t, r, b), orientation, w, h)).upright(orientation).toRaster()
}

private fun decodeRegion(file: File, stored: Rect): Bitmap {
    try {
        @Suppress("DEPRECATION") // bản thay thế chỉ có từ Android 12
        val decoder = BitmapRegionDecoder.newInstance(file.path, false)
        try {
            decoder.decodeRegion(stored, BitmapFactory.Options())?.let { return it }
        } finally {
            decoder.recycle()
        }
    } catch (_: IOException) {
        // GIF, BMP… không đọc được từng vùng: giải nén cả ảnh.
    }
    val full = BitmapFactory.decodeFile(file.path) ?: throw IOException("Không đọc được ảnh")
    return Bitmap.createBitmap(full, stored.left, stored.top, stored.width(), stored.height())
}

/** Ma trận xoay/lật từ ảnh lưu trong file sang ảnh hiển thị theo thẻ EXIF Orientation. */
private fun uprightMatrix(orientation: Int) = Matrix().apply {
    when (orientation) {
        2 -> postScale(-1f, 1f)
        3 -> postRotate(180f)
        4 -> postScale(1f, -1f)
        5 -> { postRotate(90f); postScale(-1f, 1f) }
        6 -> postRotate(90f)
        7 -> { postRotate(-90f); postScale(-1f, 1f) }
        8 -> postRotate(-90f)
    }
}

private fun Bitmap.upright(orientation: Int): Bitmap =
    if (orientation == 1) this else Bitmap.createBitmap(this, 0, 0, width, height, uprightMatrix(orientation), false)

/** Đổi một vùng trên ảnh hiển thị ([w] x [h]) về tọa độ trong file. */
private fun toStored(display: Rect, orientation: Int, w: Int, h: Int): Rect {
    if (orientation == 1) return Rect(display)
    val storedW = if (orientation >= 5) h else w
    val storedH = if (orientation >= 5) w else h
    val matrix = uprightMatrix(orientation)
    val bounds = RectF(0f, 0f, storedW.toFloat(), storedH.toFloat())
    matrix.mapRect(bounds)
    matrix.postTranslate(-bounds.left, -bounds.top)
    val inverse = Matrix().also { matrix.invert(it) }
    val r = RectF(display)
    inverse.mapRect(r)
    return Rect(r.left.roundToInt(), r.top.roundToInt(), r.right.roundToInt(), r.bottom.roundToInt())
}

private val EXIF_TAGS = listOf(
    ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
    ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
    ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_SOFTWARE, ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
    ExifInterface.TAG_LENS_MAKE, ExifInterface.TAG_LENS_MODEL, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME,
    ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_EXPOSURE_BIAS_VALUE, ExifInterface.TAG_EXPOSURE_PROGRAM,
    ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE,
    ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM,
    ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
    ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF, ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
)

/** Ảnh ghi ra đã xoay đúng chiều nên Orientation luôn là 1. */
private fun copyExif(from: File, to: File, width: Int, height: Int) {
    val source = ExifInterface(from)
    // Trình chọn ảnh của Android thay tọa độ bằng số 0; chép lại sẽ thành một địa điểm sai.
    val located = source.latLong?.any { it != 0.0 } == true
    val values = EXIF_TAGS.filter { located || !it.startsWith("GPS") }.mapNotNull { tag -> source.getAttribute(tag)?.let { tag to it } }
    if (values.isEmpty()) return
    ExifInterface(to).apply {
        values.forEach { (tag, value) -> setAttribute(tag, value) }
        setAttribute(ExifInterface.TAG_ORIENTATION, "1")
        setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, width.toString())
        setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, height.toString())
        saveAttributes()
    }
}
