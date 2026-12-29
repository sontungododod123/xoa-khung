package com.xoakhung.app.core

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

expect fun repoFile(path: String): ByteArray
expect fun record(path: String, text: String): Boolean

/** Android và iPhone phải cho kết quả giống hệt nhau: cùng so với golden.txt. Ghi lại file đó: XK_RECORD=1 gradlew -p ios/Core jvmTest */
class SameResultTest {
    private fun hash(bytes: ByteArray) = bytes.fold(-3750763034362895579L) { h, b -> (h xor (b.toLong() and 0xFF)) * 1099511628211L }.toULong().toString(16)

    /** Ảnh có hạt và mảng sáng tối, bọc khung một màu với vài vạch chữ. */
    private fun framed(seed: Int): Raster {
        val rnd = Random(seed)
        val w = 300 + rnd.nextInt(500)
        val h = 300 + rnd.nextInt(500)
        val all = rnd.nextInt(3) == 0
        val side = if (all) 6 + rnd.nextInt(w / 14) else 0
        val top = if (all) side else 0
        val bottom = if (rnd.nextInt(5) == 0) 0 else h / 14 + rnd.nextInt(h / 8)
        val paper = if (rnd.nextBoolean()) 255 else 12 + rnd.nextInt(30)
        val base = 60 + rnd.nextInt(120)
        val grain = 4 + rnd.nextInt(14)
        val px = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val out = x < side || x >= w - side || y < top || y >= h - bottom
            val text = out && y > h - bottom * 2 / 3 && y < h - bottom / 2 && x in w / 12..w / 3 && x / 5 % 2 == 0
            val v = when {
                text -> 255 - paper
                out -> paper
                else -> (base + (x / 40 + y / 55) % 4 * 14 + rnd.nextInt(grain)).coerceAtMost(255)
            }
            px[y * w + x] = (255 shl 24) or (v shl 16) or ((v * 9 / 10) shl 8) or (v * 4 / 5)
        }
        return Raster(w, h, px)
    }

    private fun show(f: Frame) = "${f.insets.run { "$left,$top,$right,$bottom" }} ${f.sure} ${f.corner}"

    @Test fun sameAsAndroid() {
        val lines = ArrayList<String>()
        for (seed in 0 until 60) {
            val r = framed(seed)
            val half = Raster(r.width / 2, r.height / 2, IntArray((r.width / 2) * (r.height / 2)) { r.argb[it / (r.width / 2) * 2 * r.width + it % (r.width / 2) * 2] })
            val located = FrameDetector.locate(half, r.width, r.height) { l, t, right, b ->
                Raster(right - l, b - t, IntArray((right - l) * (b - t)) { r.argb[(t + it / (right - l)) * r.width + l + it % (right - l)] })
            }
            lines += "$seed ${show(FrameDetector.detect(r))} | ${show(located)} | ${FrameDetector.obvious(r) != null}"
        }
        for (name in listOf("base420", "base444_rst", "base422_rst", "prog420", "prog444", "gray", "gray_prog", "exif_thumb")) {
            val file = repoFile("app/src/test/resources/$name.jpg")
            val jpeg = LosslessJpeg.open(file)
            val (x, y) = jpeg.grid(false)!!
            for (keep in listOf(true, false)) lines += "$name $keep ${hash(LosslessJpeg.crop(file, x, y, jpeg.width - x - 5, jpeg.height - y - 7, keep))}"
        }
        val text = lines.joinToString("\n", postfix = "\n")
        if (!record("ios/Core/golden.txt", text)) assertEquals(repoFile("ios/Core/golden.txt").decodeToString().replace("\r", ""), text)
    }
}
