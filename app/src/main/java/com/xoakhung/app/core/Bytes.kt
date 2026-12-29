package com.xoakhung.app.core

/** Ghi nối đuôi, tự nới chỗ. Lõi chạy trên cả Android lẫn iPhone nên không dùng được lớp của Java. */
internal class ByteSink(capacity: Int) {
    private var data = ByteArray(capacity.coerceAtLeast(64))
    var size = 0; private set

    fun write(value: Int) {
        if (size == data.size) data = data.copyOf(grown(size + 1))
        data[size++] = value.toByte()
    }

    fun write(from: ByteArray) {
        if (size + from.size > data.size) data = data.copyOf(grown(size + from.size))
        from.copyInto(data, size)
        size += from.size
    }

    private fun grown(least: Int) = maxOf(least, data.size + data.size / 2)
    fun toByteArray() = data.copyOf(size)
}

/** Đọc, sửa số 2 và 4 byte trong [data]; vị trí tính từ [base]. */
internal class Numbers(private val data: ByteArray, private val base: Int, private val little: Boolean) {
    private fun byte(p: Int): Int { require(p >= 0); return data[base + p].toInt() and 0xFF }

    fun short(p: Int) = if (little) byte(p) or (byte(p + 1) shl 8) else (byte(p) shl 8) or byte(p + 1)
    fun int(p: Int) = if (little) short(p) or (short(p + 2) shl 16) else (short(p) shl 16) or short(p + 2)

    fun putShort(p: Int, v: Int) {
        require(p >= 0)
        data[base + p] = (if (little) v else v shr 8).toByte()
        data[base + p + 1] = (if (little) v shr 8 else v).toByte()
    }

    fun putInt(p: Int, v: Int) {
        putShort(p, if (little) v else v shr 16)
        putShort(p + 2, if (little) v shr 16 else v)
    }
}
