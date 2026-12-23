package com.xoakhung.app.core

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class LosslessJpegTest {
    private val files = listOf(
        "base420", "base444_rst", "base422_rst", "prog420", "prog444", "gray", "gray_prog", "exif_thumb",
    )

    private fun load(name: String) = javaClass.getResource("/$name.jpg")!!.readBytes()
    private fun decode(b: ByteArray): BufferedImage = ImageIO.read(ByteArrayInputStream(b))

    /** Pixel phải trùng tuyệt đối; chừa 2 px sát vết cắt vì bộ giải mã nội suy màu qua ranh giới đó. */
    private fun assertSamePixels(name: String, original: BufferedImage, cropped: BufferedImage, x: Int, y: Int, w: Int, h: Int) {
        assertEquals("$name rộng", w, cropped.width)
        assertEquals("$name cao", h, cropped.height)
        for (j in 0 until h) for (i in 0 until w) {
            val nearCut = (x > 0 && i < 2) || (y > 0 && j < 2) ||
                (x + w < original.width && i >= w - 2) || (y + h < original.height && j >= h - 2)
            if (!nearCut && original.getRGB(x + i, y + j) != cropped.getRGB(i, j)) {
                throw AssertionError("$name lệch pixel tại ($i,$j)")
            }
        }
    }

    @Test fun `cat canh duoi giu nguyen tung pixel`() = files.forEach {
        val src = load(it)
        assertSamePixels(it, decode(src), decode(LosslessJpeg.crop(src, 0, 0, 331, 250)), 0, 0, 331, 250)
    }

    @Test fun `cat ca bon phia khi trung ranh gioi khoi`() = files.forEach {
        val src = load(it)
        assertSamePixels(it, decode(src), decode(LosslessJpeg.crop(src, 32, 16, 271, 233)), 32, 16, 271, 233)
    }

    @Test fun `khong cat gi thi anh y nguyen`() = files.forEach {
        val src = load(it)
        assertSamePixels(it, decode(src), decode(LosslessJpeg.crop(src, 0, 0, 331, 297)), 0, 0, 331, 297)
    }

    @Test fun `mep trai lech khoi thi tu choi`() {
        assertThrows(LosslessJpeg.Unsupported::class.java) { LosslessJpeg.crop(load("base420"), 5, 0, 100, 100) }
    }

    @Test fun `tep hong khong lam sap`() {
        val src = load("base420")
        for (cut in listOf(0, 3, 50, 300, 620)) {
            try { LosslessJpeg.crop(src.copyOf(cut), 0, 0, 331, 250) } catch (_: LosslessJpeg.Unsupported) { }
        }
        val noisy = src.copyOf().also { for (i in 700 until it.size step 37) it[i] = (it[i] + 91).toByte() }
        try { LosslessJpeg.crop(noisy, 0, 0, 331, 250) } catch (_: LosslessJpeg.Unsupported) { }
    }

    private fun jpeg(w: Int, h: Int, type: Int): ByteArray {
        val img = BufferedImage(w, h, type)
        for (y in 0 until h) for (x in 0 until w) img.setRGB(x, y, (x * 255 / w shl 16) or (y * 255 / h shl 8) or ((x * 7 + y * 13) and 255))
        return java.io.ByteArrayOutputStream().also { ImageIO.write(img, "jpg", it) }.toByteArray()
    }

    /** Chèn các đoạn (mã, dữ liệu) vào ngay sau SOI. */
    private fun ByteArray.withSegments(vararg segments: Pair<Int, ByteArray>) = copyOf(2) +
        segments.map { (m, d) -> byteArrayOf(0xFF.toByte(), m.toByte(), ((d.size + 2) shr 8).toByte(), (d.size + 2).toByte()) + d }.reduce(ByteArray::plus) +
        copyOfRange(2, size)

    private fun ultraHdr(): ByteArray {
        val map = jpeg(160, 120, BufferedImage.TYPE_BYTE_GRAY).withSegments(0xE1 to "http://ns.adobe.com/xap/1.0/\u0000<x xmlns:hdrgm=\"http://ns.adobe.com/hdr-gain-map/1.0/\" hdrgm:GainMapMax=\"2.5\"/>".toByteArray())
        val main = jpeg(640, 480, BufferedImage.TYPE_INT_RGB).withSegments(0xE2 to UltraHdr.index(), 0xE1 to UltraHdr.container(map.size))
        return UltraHdr.join(main, 6, map)
    }

    @Test fun `giu lop HDR khi cat`() {
        val src = ultraHdr()
        val original = LosslessJpeg.open(src)
        assertEquals(160, original.gainMap!!.width)
        assertEquals("mép trái phải khớp cả lưới khối của ảnh HDR nhỏ hơn 4 lần", 32 to 32, original.grid(hdr = true))
        val out = LosslessJpeg.crop(src, 64, 32, 512, 400)
        val map = LosslessJpeg.open(out).gainMap!!
        assertEquals(128 to 100, map.width to map.height)
        assertTrue("thông số HDR phải còn", "GainMapMax=\"2.5\"" in String(out, Charsets.ISO_8859_1))
        val from = Regex("Item:Length=\"(\\d+)\"").find(String(out, Charsets.ISO_8859_1))!!.groupValues[1].toInt()
        val tail = out.copyOfRange(out.size - from, out.size)
        assertSamePixels("ảnh HDR phụ", decode(src.copyOfRange(src.size - original.gainMapSize(src), src.size)), decode(tail), 16, 8, 128, 100)
        assertSamePixels("ảnh chính", decode(src), decode(out), 64, 32, 512, 400)
    }

    @Test fun `lech luoi HDR thi bo lop HDR chu khong lam hong anh`() {
        val src = ultraHdr()
        val out = LosslessJpeg.crop(src, 16, 0, 600, 480)
        assertEquals(null, LosslessJpeg.open(out).gainMap)
        assertTrue("hdrgm" !in String(out, Charsets.ISO_8859_1))
        assertSamePixels("ảnh chính", decode(src), decode(out), 16, 0, 600, 480)
    }

    private fun LosslessJpeg.gainMapSize(src: ByteArray) =
        Regex("Item:Length=\"(\\d+)\"").find(String(src, Charsets.ISO_8859_1))!!.groupValues[1].toInt().also { check(gainMap != null) }

    private fun exifOf(jpeg: ByteArray): ByteArray? {
        var p = 2
        while (jpeg[p + 1].toInt() and 0xFF != 0xDA) {
            val len = ((jpeg[p + 2].toInt() and 0xFF) shl 8) or (jpeg[p + 3].toInt() and 0xFF)
            if (jpeg[p + 1].toInt() and 0xFF == 0xE1) return jpeg.copyOfRange(p + 4, p + 2 + len)
            p += 2 + len
        }
        return null
    }

    @Test fun `exif giu lai nhung bo anh thu nho con khung`() {
        val exif = exifOf(LosslessJpeg.crop(load("exif_thumb"), 0, 0, 331, 250))!!
        assertEquals(6, ExifPatch.orientation(exif))
        val text = String(exif, Charsets.ISO_8859_1)
        assertTrue("TestCam" in text)
        assertTrue("thumbnail phải bị xóa", "\u00FF\u00D8\u00FF" !in text)
        // ImageLength (0x0101) nằm ở mục thứ hai của IFD0
        assertEquals(250, exif[6 + 8 + 2 + 12 + 11].toInt() and 0xFF)
    }

    @Test fun `xoa thong tin rieng tu van giu huong xoay`() {
        val exif = exifOf(LosslessJpeg.crop(load("exif_thumb"), 0, 0, 331, 250, keepMetadata = false))!!
        assertEquals(6, ExifPatch.orientation(exif))
        assertTrue("TestCam" !in String(exif, Charsets.ISO_8859_1))
        assertArrayEquals(ExifPatch.minimal(6), exif)
    }

    /** Chạy với ảnh thật trên máy: đặt biến môi trường XK_SAMPLES trỏ tới thư mục ảnh. */
    @Test fun `anh that tren may`() {
        val dir = System.getenv("XK_SAMPLES")
        assumeTrue(dir != null)
        for (f in File(dir!!).listFiles()!!.filter { it.extension in setOf("jpg", "png") }.sorted()) {
            val img = ImageIO.read(f)
            val r = Raster(img.width, img.height, img.getRGB(0, 0, img.width, img.height, null, 0, img.width))
            val t0 = System.nanoTime()
            val found = FrameDetector.detect(r).insets
            println("${f.name} ${img.width}x${img.height} -> $found còn ${img.width - found.left - found.right}x${img.height - found.top - found.bottom} (${(System.nanoTime() - t0) / 1_000_000} ms)")
            if (f.extension == "jpg") {
                val h = img.height - found.bottom
                val t1 = System.nanoTime()
                val out = LosslessJpeg.crop(f.readBytes(), 0, 0, img.width, h)
                println("   cắt nguyên gốc ${f.length()} -> ${out.size} byte (${(System.nanoTime() - t1) / 1_000_000} ms)")
                assertSamePixels(f.name, img, decode(out), 0, 0, img.width, h)
            }
            assertTrue(abs(found.bottom) > 0)
        }
    }
}
