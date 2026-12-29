package com.xoakhung.app.core

import kotlin.math.roundToInt

/**
 * Cắt JPEG ở mức hệ số DCT: bỏ các khối nằm ngoài vùng giữ rồi mã hóa Huffman lại,
 * không giải nén ra pixel nên không mất chất lượng.
 *
 * Mép trái/trên phải trùng ranh giới khối ([grid]); mép phải/dưới cắt được ở bất kỳ pixel nào.
 *
 * JPEG tuần tự (gần như mọi ảnh từ camera) được đọc tới đâu ghi tới đó nên ảnh 200MP cũng chỉ tốn vài khối trong RAM.
 * JPEG lũy tiến phải giữ hết hệ số, khoảng 3 byte mỗi pixel.
 */
class LosslessJpeg private constructor(private val src: ByteArray) {

    class Unsupported(message: String) : Exception(message)

    private class Component(val id: Int, val h: Int, val v: Int, val quant: Int) {
        var blocksPerLine = 0
        var blocksPerColumn = 0
        /** Số khối thật (không tính phần đệm) – dùng cho scan không xen kẽ. */
        var scanWidth = 0
        var scanHeight = 0
        /** Hệ số của mọi khối theo thứ tự zigzag, 64 giá trị mỗi khối. Chỉ dùng khi không đọc tuần tự được. */
        var coefs = ShortArray(0)
        var pred = 0
        var dcTable = 0
        var acTable = 0
    }

    private class Segment(val marker: Int, val start: Int, val end: Int)

    var width = 0; private set
    var height = 0; private set
    private var hMax = 1
    private var vMax = 1
    private val mcuWidth get() = 8 * hMax
    private val mcuHeight get() = 8 * vMax

    private var progressive = false
    private var components = emptyList<Component>()
    private val segments = ArrayList<Segment>()
    private val quantSegments = ArrayList<Segment>()
    private val dcTables = arrayOfNulls<IntArray>(4)
    private val acTables = arrayOfNulls<IntArray>(4)
    private var restartInterval = 0
    private var firstScan = -1

    /** Ảnh phụ ghi độ sáng HDR (Ultra HDR), nằm nối đuôi sau ảnh chính. */
    val gainMap: LosslessJpeg? by lazy { runCatching(::findGainMap).getOrNull() }

    /** Có đoạn video ngắn nối đuôi (ảnh động). Bản đã cắt không giữ được phần này. */
    val hasVideo get() = segments.any { s -> xmp(s)?.let { "MotionPhoto" in it || "MicroVideo" in it } == true }

    /**
     * Mép trái và mép trên phải là bội của cặp số này thì mới khỏi nén lại.
     * Với [hdr], số đó phải khớp cả lưới khối của ảnh phụ; null nếu ảnh không có HDR.
     */
    fun grid(hdr: Boolean): Pair<Int, Int>? {
        if (!hdr) return mcuWidth to mcuHeight
        val map = gainMap ?: return null
        if (width % map.width != 0 || height % map.height != 0) return width to height // tỉ lệ lẻ: chỉ khớp khi không cắt mép trái/trên
        return lcm(mcuWidth, width / map.width * map.mcuWidth) to lcm(mcuHeight, height / map.height * map.mcuHeight)
    }

    // ---------------------------------------------------------------- đọc cấu trúc

    private fun u8(p: Int): Int {
        if (p >= src.size) throw Unsupported("Tệp JPEG bị cụt")
        return src[p].toInt() and 0xFF
    }

    private fun u16(p: Int) = (u8(p) shl 8) or u8(p + 1)

    private fun parseHeader() {
        if (src.size < 4 || u16(0) != 0xFFD8) throw Unsupported("Không phải JPEG")
        var p = 2
        while (true) {
            while (u8(p) != 0xFF) p++
            while (u8(p) == 0xFF) p++
            val marker = u8(p++)
            if (marker == 0xD9) throw Unsupported("JPEG không có dữ liệu ảnh")
            val seg = Segment(marker, p + 2, p + u16(p))
            if (seg.end > src.size) throw Unsupported("Tệp JPEG bị cụt")
            when (marker) {
                0xDA -> { firstScan = p - 2; break }
                0xDB -> quantSegments += seg
                0xC4 -> readHuffman(seg)
                0xDD -> restartInterval = u16(seg.start)
                0xC0, 0xC1, 0xC2 -> readFrame(seg)
                in 0xE0..0xEF, 0xFE -> segments += seg
                in 0xC3..0xCF -> throw Unsupported("Kiểu JPEG hiếm (SOF${marker - 0xC0})")
            }
            p = seg.end
        }
        if (components.isEmpty()) throw Unsupported("JPEG thiếu thông tin khung hình")
    }

    private fun readFrame(seg: Segment) {
        if (components.isNotEmpty()) throw Unsupported("JPEG nhiều khung hình")
        progressive = seg.marker == 0xC2
        if (u8(seg.start) != 8) throw Unsupported("JPEG 12 bit")
        height = u16(seg.start + 1)
        width = u16(seg.start + 3)
        val n = u8(seg.start + 5)
        if (width == 0 || height == 0 || n !in 1..4) throw Unsupported("Kích thước JPEG không hợp lệ")
        components = List(n) {
            val p = seg.start + 6 + it * 3
            // Ảnh một kênh: hệ số lấy mẫu không có ý nghĩa, coi như 1x1.
            val h = if (n == 1) 1 else u8(p + 1) shr 4
            val v = if (n == 1) 1 else u8(p + 1) and 15
            if (h !in 1..4 || v !in 1..4) throw Unsupported("Hệ số lấy mẫu không hợp lệ")
            Component(u8(p), h, v, u8(p + 2))
        }
        hMax = components.maxOf { it.h }
        vMax = components.maxOf { it.v }
    }

    /** Bảng tra 16 bit: (độ dài mã shl 8) | ký hiệu; 0 = mã không hợp lệ. */
    private fun readHuffman(seg: Segment) {
        var p = seg.start
        while (p < seg.end) {
            val tc = u8(p) shr 4
            val th = u8(p) and 15
            if (th > 3 || tc > 1) throw Unsupported("Bảng Huffman không hợp lệ")
            val table = IntArray(65536)
            var sym = p + 17
            var code = 0
            for (len in 1..16) {
                repeat(u8(p + len)) {
                    val from = code shl (16 - len)
                    val to = from + (1 shl (16 - len))
                    if (to > 65536) throw Unsupported("Bảng Huffman không hợp lệ")
                    table.fill((len shl 8) or u8(sym++), from, to)
                    code++
                }
                code = code shl 1
            }
            (if (tc == 0) dcTables else acTables)[th] = table
            p = sym
        }
    }

    // ---------------------------------------------------------------- giải mã hệ số

    private inner class Bits(var pos: Int) {
        private var buf = 0L
        private var count = 0

        private fun fill() {
            while (count <= 48) {
                var b = 0
                if (pos < src.size) {
                    b = src[pos].toInt() and 0xFF
                    if (b != 0xFF) pos++
                    else if (pos + 1 < src.size && src[pos + 1].toInt() == 0) pos += 2
                    else b = 0 // gặp marker: cấp bit 0, đứng yên tại chỗ
                }
                buf = (buf shl 8) or b.toLong()
                count += 8
            }
        }

        fun symbol(table: IntArray): Int {
            if (count < 16) fill()
            val e = table[(buf ushr (count - 16)).toInt() and 0xFFFF]
            if (e == 0) throw Unsupported("Dữ liệu JPEG bị lỗi")
            count -= e ushr 8
            return e and 0xFF
        }

        fun bits(n: Int): Int {
            if (n == 0) return 0
            if (count < n) fill()
            count -= n
            return (buf ushr count).toInt() and ((1 shl n) - 1)
        }

        fun signed(n: Int): Int {
            if (n == 0) return 0
            if (n > 15) throw Unsupported("Dữ liệu JPEG bị lỗi")
            val v = bits(n)
            return if (v < (1 shl (n - 1))) v - (1 shl n) + 1 else v
        }

        fun restart() {
            buf = 0
            count = 0
            while (pos + 1 < src.size) {
                val m = src[pos + 1].toInt() and 0xFF
                if (src[pos].toInt() and 0xFF == 0xFF && m != 0 && m != 0xFF) {
                    if (m in 0xD0..0xD7) pos += 2
                    return
                }
                pos++
            }
        }
    }

    private fun layout() {
        val mcusX = ceilDiv(width, mcuWidth)
        val mcusY = ceilDiv(height, mcuHeight)
        for (c in components) {
            c.blocksPerLine = mcusX * c.h
            c.blocksPerColumn = mcusY * c.v
            c.scanWidth = ceilDiv(ceilDiv(width * c.h, hMax), 8)
            c.scanHeight = ceilDiv(ceilDiv(height * c.v, vMax), 8)
        }
    }

    /** Đọc hết mọi scan vào bộ nhớ. */
    private fun decodeAll() {
        for (c in components) {
            val blocks = c.blocksPerLine * c.blocksPerColumn
            if (blocks > Int.MAX_VALUE / 64) throw Unsupported("Ảnh quá lớn")
            c.coefs = ShortArray(blocks * 64)
        }
        var p = firstScan
        while (true) {
            while (p < src.size && u8(p) != 0xFF) p++
            while (p < src.size && u8(p) == 0xFF) p++
            if (p >= src.size) return // thiếu EOI nhưng đã đọc hết scan
            val marker = u8(p++)
            if (marker == 0xD9) return
            if (marker == 0 || marker in 0xD0..0xD7) continue
            val seg = Segment(marker, p + 2, p + u16(p))
            p = seg.end
            when (marker) {
                0xDA -> p = Scan(seg).readAll()
                0xC4 -> readHuffman(seg)
                0xDD -> restartInterval = u16(seg.start)
                0xDB -> throw Unsupported("Bảng lượng tử đổi giữa chừng")
            }
        }
    }

    private inner class Scan(seg: Segment) {
        val parts: List<Component>
        private val ss: Int
        private val se: Int
        private val ah: Int
        private val al: Int
        private val bits = Bits(seg.end)
        private var eobRun = 0

        init {
            val n = u8(seg.start)
            parts = List(n) {
                val id = u8(seg.start + 1 + it * 2)
                val t = u8(seg.start + 2 + it * 2)
                val c = components.find { c -> c.id == id } ?: throw Unsupported("Scan không hợp lệ")
                c.dcTable = (t shr 4) and 3
                c.acTable = t and 3
                c
            }
            val q = seg.start + 1 + n * 2
            ss = u8(q)
            se = u8(q + 1)
            ah = u8(q + 2) shr 4
            al = u8(q + 2) and 15
            if (se > 63 || ss > se || al > 13) throw Unsupported("Scan không hợp lệ")
        }

        private fun table(tables: Array<IntArray?>, i: Int) = tables[i] ?: throw Unsupported("Thiếu bảng Huffman")

        /** Đọc cả scan vào [Component.coefs], trả về chỗ kết thúc scan. */
        fun readAll(): Int {
            walk(ceilDiv(height, mcuHeight)) { c, x, y -> block(c, c.coefs, (y * c.blocksPerLine + x) * 64) }
            return bits.pos
        }

        /** Đi qua mọi khối theo đúng thứ tự lưu trong file, tối đa [rows] hàng MCU. */
        inline fun walk(rows: Int, visit: (Component, Int, Int) -> Unit) {
            components.forEach { it.pred = 0 }
            val single = parts.singleOrNull()
            val unitsX = single?.scanWidth ?: ceilDiv(width, mcuWidth)
            val unitsY = single?.scanHeight ?: rows
            for (unit in 0 until unitsX * unitsY) {
                if (restartInterval > 0 && unit > 0 && unit % restartInterval == 0) {
                    bits.restart()
                    eobRun = 0
                    parts.forEach { it.pred = 0 }
                }
                val ux = unit % unitsX
                val uy = unit / unitsX
                if (single != null) visit(single, ux, uy)
                else for (c in parts) for (v in 0 until c.v) for (h in 0 until c.h) visit(c, ux * c.h + h, uy * c.v + v)
            }
        }

        fun block(c: Component, z: ShortArray, at: Int) {
            if (!progressive) {
                c.pred += bits.signed(bits.symbol(table(dcTables, c.dcTable)))
                z[at] = c.pred.toShort()
                val ac = table(acTables, c.acTable)
                var k = 1
                while (k < 64) {
                    val rs = bits.symbol(ac)
                    val s = rs and 15
                    if (s == 0) {
                        if (rs != 0xF0) break
                        k += 16
                        continue
                    }
                    k += rs shr 4
                    if (k > 63) throw Unsupported("Dữ liệu JPEG bị lỗi")
                    z[at + k++] = bits.signed(s).toShort()
                }
                return
            }
            if (ss == 0) {
                if (ah == 0) {
                    c.pred += bits.signed(bits.symbol(table(dcTables, c.dcTable)))
                    z[at] = (c.pred shl al).toShort()
                } else if (bits.bits(1) == 1) {
                    z[at] = (z[at].toInt() or (1 shl al)).toShort()
                }
                return
            }
            val ac = table(acTables, c.acTable)
            var k = ss
            if (ah == 0) {
                if (eobRun > 0) { eobRun--; return }
                while (k <= se) {
                    val rs = bits.symbol(ac)
                    val r = rs shr 4
                    val s = rs and 15
                    if (s == 0) {
                        if (r < 15) { eobRun = (1 shl r) - 1 + bits.bits(r); return }
                        k += 16
                        continue
                    }
                    k += r
                    if (k > 63) throw Unsupported("Dữ liệu JPEG bị lỗi")
                    z[at + k++] = (bits.signed(s) shl al).toShort()
                }
                return
            }
            // Tinh chỉnh AC (ITU T.81 G.1.2.3)
            val plus = 1 shl al
            fun refine(i: Int) {
                val v = z[i].toInt()
                if (bits.bits(1) == 1 && (v and plus) == 0) z[i] = (if (v >= 0) v + plus else v - plus).toShort()
            }
            if (eobRun == 0) {
                while (k <= se) {
                    val rs = bits.symbol(ac)
                    var r = rs shr 4
                    var value = 0
                    if (rs and 15 == 0) {
                        if (r < 15) { eobRun = (1 shl r) + bits.bits(r); break }
                    } else {
                        value = if (bits.bits(1) == 1) plus else -plus
                    }
                    while (k <= se) {
                        val i = at + k++
                        if (z[i].toInt() != 0) { refine(i); continue }
                        if (r == 0) { if (value != 0) z[i] = value.toShort(); break }
                        r--
                    }
                }
            }
            if (eobRun > 0) {
                while (k <= se) { val i = at + k++; if (z[i].toInt() != 0) refine(i) }
                eobRun--
            }
        }
    }

    // ---------------------------------------------------------------- ghi lại

    private class Encoder(val out: ByteSink) {
        private var buf = 0
        private var count = 0

        fun put(code: Int, len: Int) {
            for (i in len - 1 downTo 0) {
                buf = (buf shl 1) or ((code ushr i) and 1)
                if (++count == 8) {
                    out.write(buf)
                    if (buf == 0xFF) out.write(0)
                    buf = 0
                    count = 0
                }
            }
        }

        fun flush() { while (count != 0) put(1, 1) }
    }

    /** Không dùng hàm inline ở đây: trình biên dịch cho iPhone hỏng khi chép hàm của lớp lồng ra ngoài. Kiểu riêng thì khỏi bọc số nguyên. */
    private fun interface Symbols { fun take(table: Int, symbol: Int, extra: Int, bits: Int) }

    private inner class Window(x0: Int, y0: Int, w: Int, h: Int) {
        private val mcusX = x0 / mcuWidth until x0 / mcuWidth + ceilDiv(w, mcuWidth)
        private val mcusY = y0 / mcuHeight until y0 / mcuHeight + ceilDiv(h, mcuHeight)
        /** Một scan chứa đủ mọi thành phần thì khối trong file đã nằm đúng thứ tự cần ghi ra. */
        private val streaming = !progressive && u8(firstScan + 4) == components.size

        init { if (!streaming) decodeAll() }

        /** Duyệt các khối của vùng giữ lại theo thứ tự ghi ra: (thành phần, mảng hệ số, vị trí khối trong mảng). */
        private inline fun forEachBlock(visit: (Int, ShortArray, Int) -> Unit) {
            if (streaming) {
                val seg = Segment(0xDA, firstScan + 4, firstScan + 2 + u16(firstScan + 2))
                val scan = Scan(seg)
                val z = ShortArray(64)
                scan.walk(mcusY.last + 1) { c, x, y ->
                    z.fill(0)
                    scan.block(c, z, 0)
                    if (x / c.h in mcusX && y / c.v in mcusY) visit(components.indexOf(c), z, 0)
                }
            } else for (my in mcusY) for (mx in mcusX) for ((ci, c) in components.withIndex()) {
                for (v in 0 until c.v) for (hh in 0 until c.h) visit(ci, c.coefs, ((my * c.v + v) * c.blocksPerLine + mx * c.h + hh) * 64)
            }
        }

        /** Duyệt mọi ký hiệu Huffman của vùng giữ lại: (bảng, ký hiệu, giá trị kèm theo, số bit). */
        fun forEachSymbol(emit: Symbols) {
            val preds = IntArray(components.size)
            forEachBlock { ci, z, at ->
                val t = if (ci == 0) 0 else 1
                val dc = z[at].toInt()
                val diff = dc - preds[ci]
                preds[ci] = dc
                val dcBits = bitSize(diff)
                if (dcBits > 11) throw Unsupported("Hệ số vượt chuẩn")
                emit.take(t, dcBits, if (diff < 0) diff - 1 else diff, dcBits)
                var run = 0
                for (k in 1..63) {
                    val a = z[at + k].toInt()
                    if (a == 0) { run++; continue }
                    while (run > 15) { emit.take(t + 2, 0xF0, 0, 0); run -= 16 }
                    val s = bitSize(a)
                    if (s > 10) throw Unsupported("Hệ số vượt chuẩn")
                    emit.take(t + 2, (run shl 4) or s, if (a < 0) a - 1 else a, s)
                    run = 0
                }
                if (run > 0) emit.take(t + 2, 0, 0, 0)
            }
        }
    }

    private fun write(x: Int, y: Int, w: Int, h: Int, metadata: (ByteSink) -> Unit): ByteArray {
        val window = Window(x, y, w, h)
        val freq = Array(4) { LongArray(257) }
        window.forEachSymbol { t, s, _, _ -> freq[t][s]++ }
        val tableCount = if (components.size > 1) 2 else 1
        val used = (0 until 4).filter { it % 2 < tableCount }
        val tables = Array(4) { if (it in used) HuffmanTable.optimal(freq[it]) else null }

        val out = ByteSink(src.size)
        fun w16(v: Int) { out.write(v shr 8); out.write(v) }
        fun marker(m: Int) { out.write(0xFF); out.write(m) }

        marker(0xD8)
        metadata(out)
        var wideQuant = false
        for (q in quantSegments) {
            var p = q.start
            while (p < q.end) { val wide = u8(p) shr 4 != 0; wideQuant = wideQuant || wide; p += if (wide) 129 else 65 }
            out.segment(0xDB, src.copyOfRange(q.start, q.end))
        }
        marker(if (wideQuant) 0xC1 else 0xC0)
        w16(8 + 3 * components.size); out.write(8); w16(h); w16(w); out.write(components.size)
        for (c in components) { out.write(c.id); out.write((c.h shl 4) or c.v); out.write(c.quant) }
        for (t in used) {
            val table = tables[t]!!
            marker(0xC4); w16(19 + table.symbols.size)
            out.write(((t / 2) shl 4) or (t % 2))
            for (len in 1..16) out.write(table.lengths[len])
            table.symbols.forEach { out.write(it) }
        }
        marker(0xDA); w16(6 + 2 * components.size); out.write(components.size)
        components.forEachIndexed { i, c -> out.write(c.id); out.write(if (i == 0) 0 else 0x11) }
        out.write(0); out.write(63); out.write(0)

        val enc = Encoder(out)
        window.forEachSymbol { t, s, extra, n ->
            val table = tables[t]!!
            enc.put(table.code[s], table.size[s])
            if (n > 0) enc.put(extra and ((1 shl n) - 1), n)
        }
        enc.flush()
        marker(0xD9)
        return out.toByteArray()
    }

    private fun ByteSink.segment(marker: Int, data: ByteArray) {
        write(0xFF); write(marker)
        write((data.size + 2) shr 8); write(data.size + 2)
        write(data)
    }

    private fun xmp(s: Segment) =
        if (s.marker == 0xE1 && s.starts("http://ns.adobe.com/xap/")) CharArray(s.end - s.start) { (src[s.start + it].toInt() and 0xFF).toChar() }.concatToString() else null

    private fun Segment.starts(id: String) = end - start >= id.length && id.indices.all { src[start + it].toInt() == id[it].code }

    private fun writeMetadata(out: ByteSink, w: Int, h: Int, keep: Boolean, gainMapSize: Int) {
        for (s in segments) {
            val data = src.copyOfRange(s.start, s.end)
            when (s.marker) {
                0xE0 -> if (s.starts("JFIF\u0000")) out.segment(s.marker, data.copyOf(14).also { it[12] = 0; it[13] = 0 }) // bỏ ảnh thu nhỏ
                0xE1 -> when {
                    s.starts("Exif\u0000\u0000") -> {
                        if (keep) out.segment(s.marker, ExifPatch.afterCrop(data, w, h))
                        else ExifPatch.orientation(data).takeIf { it in 2..8 }?.let { out.segment(s.marker, ExifPatch.minimal(it)) }
                    }
                    // XMP mô tả ảnh HDR phụ / video động nằm sau ảnh chính thì bỏ, vì số liệu trong đó không còn khớp.
                    keep -> xmp(s)?.let { text ->
                        if (listOf("hdrgm", "GContainer", "Container:", "MicroVideo", "MotionPhoto", "xmpNote").none { it in text }) out.segment(s.marker, data)
                    }
                }
                0xE2 -> if (s.starts("ICC_PROFILE\u0000") || gainMapSize > 0 && s.starts(UltraHdr.ISO)) out.segment(s.marker, data)
                0xED -> if (keep) out.segment(s.marker, data)
                0xEE -> if (s.starts("Adobe")) out.segment(s.marker, data)
            }
        }
        if (gainMapSize > 0) out.segment(0xE1, UltraHdr.container(gainMapSize))
    }

    private fun findGainMap(): LosslessJpeg? {
        val index = segments.find { it.marker == 0xE2 && it.starts("MPF\u0000") } ?: return null
        return UltraHdr.images(src.copyOfRange(index.start, index.end)).firstNotNullOfOrNull { (offset, size) ->
            val from = index.start + UltraHdr.HEADER + offset
            if (offset <= 0 || size <= 0 || from + size > src.size) return@firstNotNullOfOrNull null
            open(src.copyOfRange(from, from + size)).takeIf { map ->
                map.segments.any { with(map) { it.marker == 0xE2 && it.starts(UltraHdr.ISO) || "hdr-gain-map" in xmp(it).orEmpty() } }
            }
        }
    }

    /** Cắt ảnh HDR phụ ở cùng chỗ với ảnh chính. */
    private fun cropGainMap(x: Int, y: Int, w: Int, h: Int): ByteArray? {
        val map = gainMap ?: return null
        val (gx, gy) = grid(hdr = true) ?: return null
        if (x % gx != 0 || y % gy != 0) return null
        val sx = width.toDouble() / map.width
        val sy = height.toDouble() / map.height
        val left = (x / sx).roundToInt()
        val top = (y / sy).roundToInt()
        map.layout()
        return map.write(left, top, (w / sx).roundToInt().coerceIn(1, map.width - left), (h / sy).roundToInt().coerceIn(1, map.height - top)) { out ->
            for (s in map.segments) if (s.marker != 0xFE && !map.run { s.starts("Exif") }) out.segment(s.marker, map.src.copyOfRange(s.start, s.end))
        }
    }

    companion object {
        /** Đọc tiêu đề. Ném [Unsupported] nếu không phải JPEG hoặc là kiểu không hỗ trợ. */
        fun open(bytes: ByteArray) = LosslessJpeg(bytes).apply { parseHeader() }

        /**
         * Phần [x], [y], [w], [h] của ảnh, dữ liệu nén giữ nguyên từng khối.
         * Lớp HDR được giữ khi [x], [y] khớp [grid] của HDR, nếu không thì bỏ.
         */
        fun crop(bytes: ByteArray, x: Int, y: Int, w: Int, h: Int, keepMetadata: Boolean = true): ByteArray {
            val jpeg = open(bytes)
            require(x >= 0 && y >= 0 && w > 0 && h > 0 && x + w <= jpeg.width && y + h <= jpeg.height)
            if (x % jpeg.mcuWidth != 0 || y % jpeg.mcuHeight != 0) throw Unsupported("Mép trái/trên không trùng ranh giới khối")
            try {
                jpeg.layout()
                val map = runCatching { jpeg.cropGainMap(x, y, w, h) }.getOrNull()
                var index = 0
                val main = jpeg.write(x, y, w, h) { out ->
                    jpeg.writeMetadata(out, w, h, keepMetadata, map?.size ?: 0)
                    index = out.size + 4 // sau mã đoạn và độ dài
                    if (map != null) jpeg.run { out.segment(0xE2, UltraHdr.index()) }
                }
                return if (map == null) main else UltraHdr.join(main, index, map)
            } catch (e: IndexOutOfBoundsException) {
                throw Unsupported("Dữ liệu JPEG bị lỗi")
            } catch (e: ArithmeticException) {
                throw Unsupported("Ảnh quá lớn")
            }
        }

        private fun lcm(a: Int, b: Int): Int {
            var x = a
            var y = b
            while (y != 0) { val r = x % y; x = y; y = r }
            return a / x * b
        }

        private fun ceilDiv(a: Int, b: Int) = (a + b - 1) / b

        private fun bitSize(v: Int) = 32 - (if (v < 0) -v else v).countLeadingZeroBits()
    }
}

/** Bảng Huffman tối ưu theo tần suất thật (ITU T.81 phụ lục K.2). */
internal class HuffmanTable private constructor(val lengths: IntArray, val symbols: IntArray) {
    val code = IntArray(256)
    val size = IntArray(256)

    init {
        var c = 0
        var i = 0
        for (len in 1..16) {
            repeat(lengths[len]) { code[symbols[i]] = c++; size[symbols[i++]] = len }
            c = c shl 1
        }
    }

    companion object {
        fun optimal(frequency: LongArray): HuffmanTable {
            val freq = frequency.copyOf(257)
            freq[256] = 1 // giữ chỗ để không có mã nào toàn bit 1
            val codeSize = IntArray(257)
            val others = IntArray(257) { -1 }
            while (true) {
                var c1 = -1
                var c2 = -1
                for (i in 0..256) if (freq[i] > 0) {
                    if (c1 < 0 || freq[i] <= freq[c1]) { c2 = c1; c1 = i }
                    else if (c2 < 0 || freq[i] <= freq[c2]) c2 = i
                }
                if (c2 < 0) break
                freq[c1] += freq[c2]
                freq[c2] = 0
                codeSize[c1]++
                while (others[c1] >= 0) { c1 = others[c1]; codeSize[c1]++ }
                others[c1] = c2
                codeSize[c2]++
                while (others[c2] >= 0) { c2 = others[c2]; codeSize[c2]++ }
            }
            val bits = IntArray(258)
            for (i in 0..256) if (codeSize[i] > 0) bits[codeSize[i]]++
            for (i in 257 downTo 17) while (bits[i] > 0) {
                var j = i - 2
                while (bits[j] == 0) j--
                bits[i] -= 2
                bits[i - 1]++
                bits[j + 1] += 2
                bits[j]--
            }
            var last = 16
            while (last > 0 && bits[last] == 0) last--
            if (last > 0) bits[last]-- // bỏ mã giữ chỗ
            val symbols = (0..255).filter { codeSize[it] > 0 }.sortedBy { codeSize[it] }
            return HuffmanTable(bits.copyOf(17), symbols.toIntArray())
        }
    }
}
