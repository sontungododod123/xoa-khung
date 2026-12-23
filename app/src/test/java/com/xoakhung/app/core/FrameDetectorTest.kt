package com.xoakhung.app.core

import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import java.util.Random
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameDetectorTest {
    private fun photo(w: Int, h: Int, level: Int = 120, noise: Double = 8.0): BufferedImage {
        val rnd = Random(3)
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) for (x in 0 until w) {
            fun c(k: Int) = (level + level * 0.5 * sin(x / (40.0 + k * 9) + y / 55.0) + rnd.nextGaussian() * noise).toInt().coerceIn(0, 255)
            img.setRGB(x, y, Color(c(0), c(1), c(2)).rgb)
        }
        return img
    }

    private fun framed(photo: BufferedImage, inset: Insets, color: Color, text: Color = Color.BLACK): Raster {
        val w = photo.width + inset.left + inset.right
        val h = photo.height + inset.top + inset.bottom
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = color
        g.fillRect(0, 0, w, h)
        g.drawImage(photo, inset.left, inset.top, null)
        if (inset.bottom > 30) {
            g.color = text
            g.font = Font(Font.SANS_SERIF, Font.BOLD, inset.bottom / 4)
            g.drawString("CAMERA 17 Ultra", w / 20, h - inset.bottom / 2)
            g.drawString("46mm f/1.67 1/100s", w / 2, h - inset.bottom / 2)
        }
        return Raster(w, h, img.getRGB(0, 0, w, h, null, 0, w))
    }

    private fun Raster.paint(x: Int, y: Int, w: Int, h: Int, color: Color) {
        for (j in y until y + h) for (i in x until min(x + w, width)) argb[j * width + i] = color.rgb
    }

    private fun quarter(r: Raster) =
        Raster(r.width / 4, r.height / 4, IntArray(r.width / 4 * (r.height / 4)) { r.argb[it / (r.width / 4) * 4 * r.width + it % (r.width / 4) * 4] })

    private fun region(r: Raster) = { left: Int, top: Int, right: Int, bottom: Int ->
        Raster(right - left, bottom - top, IntArray((right - left) * (bottom - top)) { r.argb[(top + it / (right - left)) * r.width + left + it % (right - left)] })
    }

    @Test fun `thanh trang phia duoi`() {
        val inset = Insets(bottom = 90)
        assertEquals(inset, FrameDetector.detect(framed(photo(800, 600), inset, Color.WHITE)).insets)
    }

    @Test fun `thanh den tren anh toi, nhan ra nho ty le anh`() {
        val inset = Insets(bottom = 100)
        val r = framed(photo(800, 600, level = 9, noise = 1.0), inset, Color(4, 4, 4), Color.GRAY)
        assertTrue(abs(FrameDetector.detect(r).insets.bottom - 100) <= 2)
    }

    @Test fun `khung boc bon phia`() {
        val inset = Insets(30, 30, 30, 140)
        assertEquals(inset, FrameDetector.detect(framed(photo(800, 600), inset, Color(120, 125, 118))).insets)
    }

    @Test fun `vien trang mong deu nhau`() {
        val inset = Insets(12, 12, 12, 12)
        assertEquals(inset, FrameDetector.detect(framed(photo(800, 600), inset, Color.WHITE)).insets)
    }

    @Test fun `anh doc co thanh duoi`() {
        val inset = Insets(bottom = 110)
        assertEquals(inset, FrameDetector.detect(framed(photo(600, 800), inset, Color(245, 245, 245))).insets)
    }

    @Test fun `anh khong khung thi khong cat`() {
        assertEquals(Insets(), FrameDetector.detect(framed(photo(800, 600), Insets(), Color.WHITE)).insets)
        assertEquals(Insets(), FrameDetector.detect(framed(photo(800, 610, noise = 0.0), Insets(), Color.WHITE)).insets)
    }

    @Test fun `ranh gioi nhoe thi bo luon hang pha mau`() {
        val r = framed(photo(800, 600), Insets(bottom = 90), Color.WHITE)
        for (x in 0 until r.width) { // hàng ảnh cuối cùng bị pha nửa màu khung
            val p = 599 * r.width + x
            fun mix(shift: Int) = (((r.argb[p] shr shift and 255) + 255) / 2) shl shift
            r.argb[p] = mix(16) or mix(8) or mix(0)
        }
        assertEquals(91, FrameDetector.detect(r).insets.bottom)
    }

    @Test fun `do lai o do phan giai goc`() {
        val r = framed(photo(1600, 1200), Insets(bottom = 241), Color.WHITE)
        val found = FrameDetector.locate(quarter(r), r.width, r.height, region(r))
        assertEquals(Insets(bottom = 241), found.insets)
        assertTrue(found.sure)
    }

    @Test fun `khung cuon phim cat het day lo`() {
        for (level in listOf(120, 9)) { // ảnh sáng, rồi ảnh tối chìm hẳn vào nền phim
            val black = Color(8, 8, 8)
            val r = framed(photo(800, 600, level, noise = 1.0), Insets(top = 90, bottom = 90), black, text = black)
            for (x in 10 until r.width step 48) for (y in listOf(27, r.height - 63)) r.paint(x, y, 22, 36, Color.WHITE)
            val found = FrameDetector.detect(r)
            assertEquals(Insets(top = 90, bottom = 90), found.insets)
            assertEquals(level == 120, found.sure) // không thấy ranh giới thì phải để người dùng xem lại
        }
    }

    @Test fun `khung cuon phim lech le, lo hep, co chu in o mep`() {
        val r = framed(photo(900, 600), Insets(top = 90, bottom = 90), Color(196, 108, 48), text = Color(196, 108, 48))
        for (x in 7 until r.width step 40) for (y in listOf(20, r.height - 50)) r.paint(x, y, 14, 30, Color.WHITE)
        for (x in listOf(60, 400, 700)) for (y in listOf(0, r.height - 6)) r.paint(x, y, 40, 6, Color(235, 180, 60))
        assertEquals(Insets(top = 90, bottom = 90), FrameDetector.detect(r).insets)
    }

    @Test fun `ba o vuong deu nhau trong anh khong phai khung phim`() {
        val r = framed(photo(900, 600), Insets(), Color.WHITE)
        for (x in listOf(200, 400, 600)) r.paint(x, 100, 80, 80, Color.WHITE)
        assertTrue(FrameDetector.detect(r).insets.isEmpty)
    }

    @Test fun `lo phim nam sat anh van do dung o do phan giai goc`() {
        val r = framed(photo(1600, 1200), Insets(top = 120, bottom = 120), Color(8, 8, 8), text = Color(8, 8, 8))
        for (x in 20 until r.width step 96) for (y in listOf(20, r.height - 100)) r.paint(x, y, 46, 80, Color.WHITE)
        assertEquals(Insets(top = 120, bottom = 120), FrameDetector.locate(quarter(r), r.width, r.height, region(r)).insets)
    }

    @Test fun `duong ke trang tri quanh anh cung bi cat`() {
        val r = framed(photo(800, 600), Insets(44, 44, 44, 144), Color.WHITE)
        val line = Color(150, 150, 150)
        r.paint(40, 40, 808, 4, line); r.paint(40, 644, 808, 4, line); r.paint(40, 40, 4, 608, line); r.paint(844, 40, 4, 608, line)
        assertEquals(Insets(44, 44, 44, 144), FrameDetector.detect(r).insets)
    }

    @Test fun `mot canh anh trung mau khung van cat du bon phia`() {
        val r = framed(photo(800, 600), Insets(30, 30, 30, 140), Color.WHITE)
        r.paint(30, 30, 200, 600, Color.WHITE) // mảng trắng của ảnh nằm sát khung trái
        assertEquals(Insets(30, 30, 30, 140), FrameDetector.detect(r).insets)
    }

    @Test fun `duong chan troi khong phai khung`() {
        for (bar in listOf(Insets(), Insets(bottom = 90))) assertEquals(bar, FrameDetector.detect(seaside(bar)).insets)
    }

    private fun seaside(bar: Insets): Raster {
        val r = framed(photo(800, 600), bar, Color.WHITE)
        val rnd = Random(5)
        for (y in 0 until 140) for (x in 0 until 800) { // trời phẳng, nhòe dần vào mặt đất trong 8 hàng
            val sky = 205 + (rnd.nextGaussian() * 1.2).toInt()
            val part = ((140 - y) / 8f).coerceAtMost(1f)
            fun mix(ground: Int) = (sky * part + ground * (1 - part)).toInt()
            r.argb[y * 800 + x] = Color(r.argb[y * 800 + x]).let { Color(mix(it.red), mix(it.green), mix(it.blue)) }.rgb
        }
        return r
    }

    @Test fun `anh bo tron goc thi cat sau them cho vuong`() {
        val i = Insets(40, 40, 40, 150)
        val r = framed(photo(800, 600), i, Color.WHITE)
        val radius = 24
        for (y in 0 until radius) for (x in 0 until radius) if (hypot(radius - x - 0.5, radius - y - 0.5) > radius) {
            for (px in listOf(40 + x, 839 - x)) for (py in listOf(40 + y, 639 - y)) r.argb[py * r.width + px] = Color.WHITE.rgb
        }
        val found = FrameDetector.locate(r, r.width, r.height, region(r))
        assertEquals(i, found.insets)
        assertTrue("cắt thêm ${found.corner}", found.corner in 7..12) // góc bo 24 px chừa lại 7 px trên đường chéo
        assertEquals(0, FrameDetector.locate(framed(photo(800, 600), i, Color.WHITE), r.width, r.height, region(framed(photo(800, 600), i, Color.WHITE))).corner)
    }

    @Test fun `anh man hinh khong phai anh chup`() {
        val page = framed(photo(800, 600), Insets(), Color.WHITE)
        page.paint(0, 0, 800, 600, Color(250, 250, 250))
        for (y in 20 until 580 step 30) page.paint(40, y, 300 + y % 200, 9, Color.DARK_GRAY)
        assertFalse(FrameDetector.holdsPhoto(page, Insets()))
        assertTrue(FrameDetector.holdsPhoto(framed(photo(800, 600), Insets(bottom = 90), Color.WHITE), Insets(bottom = 90)))
    }
}
