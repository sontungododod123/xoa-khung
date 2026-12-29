package com.xoakhung.app.core

/** Sửa tối thiểu trên khối EXIF gốc; mọi thẻ khác giữ nguyên từng byte. */
object ExifPatch {
    private const val HEADER = 6 // "Exif\0\0"

    private class Entry(val tag: Int, val type: Int, val valueAt: Int)

    private class Tiff(val data: ByteArray) {
        val buf = Numbers(data, HEADER, little = data[HEADER].toInt() == 'I'.code)

        fun entries(ifd: Int) = List(buf.short(ifd)) {
            val p = ifd + 2 + it * 12
            Entry(buf.short(p), buf.short(p + 2), p + 8)
        }

        fun read(e: Entry) = if (e.type == 3) buf.short(e.valueAt) else buf.int(e.valueAt)
        fun write(e: Entry, v: Int) { if (e.type == 3) buf.putShort(e.valueAt, v) else buf.putInt(e.valueAt, v) }
    }

    /** Cập nhật kích thước và xóa ảnh thu nhỏ nhúng sẵn, vì ảnh đó vẫn còn khung watermark. */
    fun afterCrop(segment: ByteArray, width: Int, height: Int): ByteArray {
        val copy = segment.copyOf()
        try {
            val t = Tiff(copy)
            val ifd0 = t.buf.int(4)
            val main = t.entries(ifd0)
            val exif = main.find { it.tag == 0x8769 }?.let { t.entries(t.read(it)) }.orEmpty()
            for (e in main + exif) when (e.tag) {
                0x0100, 0xA002 -> t.write(e, width)
                0x0101, 0xA003 -> t.write(e, height)
            }
            val next = ifd0 + 2 + main.size * 12
            val ifd1 = t.buf.int(next)
            if (ifd1 != 0) {
                t.buf.putInt(next, 0)
                val thumb = t.entries(ifd1)
                val at = thumb.find { it.tag == 0x0201 }?.let(t::read)
                val size = thumb.find { it.tag == 0x0202 }?.let(t::read)
                if (at != null && size != null) copy.fill(0, HEADER + at, HEADER + at + size)
            }
            return copy
        } catch (e: RuntimeException) { // EXIF hỏng: thà giữ nguyên còn hơn mất
            return segment
        }
    }

    fun orientation(segment: ByteArray): Int = try {
        val t = Tiff(segment)
        t.entries(t.buf.int(4)).find { it.tag == 0x0112 }?.let(t::read) ?: 1
    } catch (e: RuntimeException) {
        1
    }

    /** EXIF chỉ chứa hướng xoay, dùng khi người dùng chọn xóa thông tin riêng tư. */
    fun minimal(orientation: Int): ByteArray = "Exif\u0000\u0000MM".encodeToByteArray().copyOf(HEADER + 26).also {
        val b = Numbers(it, HEADER, little = false)
        b.putShort(2, 42); b.putInt(4, 8)
        b.putShort(8, 1); b.putShort(10, 0x0112); b.putShort(12, 3); b.putInt(14, 1); b.putShort(18, orientation)
    }
}
