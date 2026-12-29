@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class, NativeRuntimeApi::class)

package com.xoakhung.app.core

import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create
import platform.posix.memcpy

/** Cửa vào lõi cho Swift. Lỗi Kotlin lọt sang Swift sẽ làm sập app, nên mọi hàm ở đây tự bắt lỗi và trả về null. */
object Engine {
    /** [bgra]: 4 byte mỗi điểm, khớp cách máy ARM xếp một số ARGB. */
    fun raster(width: Int, height: Int, bgra: NSData): Raster {
        val pixels = IntArray(width * height)
        if (pixels.isNotEmpty()) pixels.usePinned { memcpy(it.addressOf(0), bgra.bytes, (pixels.size * 4L).convert()) }
        return Raster(width, height, pixels)
    }

    fun obvious(raster: Raster): Insets? = attempt { FrameDetector.obvious(raster) }

    fun locate(small: Raster, width: Int, height: Int, region: (Int, Int, Int, Int) -> Raster): Frame? =
        attempt { FrameDetector.locate(small, width, height, region) }

    /** -1 nếu quanh đó không có cạnh nào rõ. */
    fun snap(width: Int, height: Int, around: Insets, side: Side, radius: Int, region: (Int, Int, Int, Int) -> Raster): Int =
        attempt { FrameDetector.snap(width, height, around, side, radius, region) } ?: -1

    fun jpeg(file: NSData): Jpeg? = attempt { Jpeg(LosslessJpeg.open(file.toBytes())) }

    fun crop(file: NSData, x: Int, y: Int, width: Int, height: Int, keepMetadata: Boolean): NSData? =
        attempt { LosslessJpeg.crop(file.toBytes(), x, y, width, height, keepMetadata) }?.toData()

    /** Trả lại bộ nhớ ngay sau mỗi ảnh lớn, không chờ Kotlin tự dọn. */
    fun tidy() = GC.collect()
}

class JpegGrid(val x: Int, val y: Int, val hdr: Boolean)

class Jpeg(file: LosslessJpeg) {
    /** Lưới khớp cả lớp HDR đứng trước. */
    val grids = listOf(true, false).mapNotNull { hdr -> file.grid(hdr)?.let { (x, y) -> JpegGrid(x, y, hdr) } }
    val hasVideo = file.hasVideo
    val hasGainMap = file.gainMap != null
}

private fun <T> attempt(block: () -> T): T? = try { block() } catch (_: Throwable) { null }

private fun NSData.toBytes() = ByteArray(length.toInt()).also { if (it.isNotEmpty()) it.usePinned { p -> memcpy(p.addressOf(0), bytes, length) } }

private fun ByteArray.toData() = usePinned { NSData.create(bytes = it.addressOf(0), length = size.convert()) }
