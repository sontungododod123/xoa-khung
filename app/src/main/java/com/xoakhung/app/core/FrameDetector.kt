package com.xoakhung.app.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class Side { Left, Top, Right, Bottom;
    val opposite get() = entries[(ordinal + 2) % 4]
    val vertical get() = this == Left || this == Right
}

/** Số pixel cần cắt ở mỗi cạnh. */
data class Insets(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0) {
    val isEmpty get() = left == 0 && top == 0 && right == 0 && bottom == 0

    operator fun get(side: Side) = when (side) {
        Side.Left -> left; Side.Top -> top; Side.Right -> right; Side.Bottom -> bottom
    }

    fun with(side: Side, value: Int) = when (side) {
        Side.Left -> copy(left = value); Side.Top -> copy(top = value)
        Side.Right -> copy(right = value); Side.Bottom -> copy(bottom = value)
    }

    fun deeper(by: Int) = Insets(left + by, top + by, right + by, bottom + by)
}

class Raster(val width: Int, val height: Int, val argb: IntArray)

/**
 * Khung tìm được. [sure]: bằng chứng đủ mạnh để cắt mà không cần người xem lại.
 * [corner]: ảnh bị bo tròn góc, phải cắt sâu thêm chừng này pixel ở cả bốn phía thì góc mới vuông.
 */
class Frame(val insets: Insets, val sure: Boolean, val corner: Int = 0)

/**
 * Tìm khung watermark. Đi từ mép vào, dừng ở hàng đầu tiên mà nhiều cột đổi màu cùng lúc, rồi chấm điểm ranh giới đó.
 *
 * Khung do máy vẽ có hai dấu hiệu mà đường thẳng tự nhiên (chân trời, cạnh bàn) không có cùng lúc:
 * nền bên ngoài sạch, và màu nhảy gọn trong đúng một hàng, còn các hàng sát bên ngoài đứng yên.
 * Các ngưỡng được chọn trên bộ đo 19 kiểu khung và gần 300 ảnh không khung.
 */
object FrameDetector {
    private const val STEP = 6
    private const val NOISE_STEP = 3
    private const val TRIGGER = 0.4f
    /** Răng cưa nén JPEG lan tối đa một khối về phía khung, nên ranh giới thật nằm trong 8 hàng kế tiếp. */
    private const val RINGING = 8
    /** Đường kẻ trang trí quanh ảnh không dày quá chừng này. */
    private const val THIN = 10
    private val PHOTO_RATIOS = listOf(4 / 3.0, 3 / 4.0, 16 / 9.0, 9 / 16.0, 3 / 2.0, 2 / 3.0, 1.0)

    /**
     * Ranh giới ở [at] pixel tính từ mép. [proof] = độ sắc x độ phủ.
     * [still], [even]: nền bên ngoài đổi màu nhiều hay ít theo chiều sâu và theo chiều ngang.
     * [film]: thấy dãy lỗ phim nên chắc chắn có khung, vạch mờ cũng đủ tin.
     */
    private class Edge(val at: Int, val proof: Float, val still: Float, val even: Float, val film: Boolean) {
        val noise get() = max(still, even)
        val weak get() = noise <= 0.03f && proof >= 1.2f
        val strong get() = noise <= 0.05f && proof >= 4f || noise <= 0.5f && proof >= 12f || film && weak
        /** Có khung phim mà không thấy ranh giới: [at] chỉ là ước lượng. */
        val guess get() = film && proof == 0f
    }

    fun detect(r: Raster): Frame {
        val outer = outerEdges(r)
        val cuts = Side.entries.filter { outer.insets[it] > 0 }.associateWith { side ->
            // Đo lại trong lòng khung, vì lúc đầu mỗi cạnh đo trên cả bề ngang ảnh.
            val at = outer.insets[side]
            deepen(linesInside(r, side, outer.insets), at, min(limit(r, side), at + reach(r.width, r.height, side)))
        }
        return Frame(level(cuts), outer.sure)
    }

    /** Mép trong của lớp khung ngoài cùng ở từng phía. */
    private fun outerEdges(r: Raster): Frame {
        val edges = Side.entries.associateWith { side -> edge(Lines(r, side), limit(r, side)) }
        val sure = edges.values.any { it?.strong == true }
        // Cạnh yếu (nền mờ trùng màu ảnh) chỉ tính khi có cạnh khác làm chứng.
        var found = Side.entries.fold(Insets()) { all, side ->
            val e = edges[side]?.takeIf { !it.guess } ?: return@fold all
            val o = edges[side.opposite]
            val backed = sure || o != null && o.weak && abs(o.at - e.at) <= max(3, e.at / 8)
            if (e.strong || e.weak && backed) all.with(side, e.at) else all
        }
        if (found.isEmpty && edges.values.none { it?.guess == true }) return Frame(Insets(bottom = barByPhotoRatio(r)), false)
        // Lề trái, trên, phải thường dày bằng nhau: tìm lại cạnh còn thiếu ở đúng độ dày đã biết.
        // Có đủ một cạnh dọc và một cạnh ngang thì chắc chắn là khung bốn phía, kể cả khi ranh giới tàng hình.
        val around = (found.left > 0 || found.right > 0) && (found.top > 0 || found.bottom > 0)
        for (side in Side.entries) if (found[side] == 0) {
            val known = (if (side.vertical) listOf(found[side.opposite], found.top) else listOf(found.left, found.right, found[side.opposite])).filter { it > 0 }.distinct()
            // Khung phim đối xứng, nên không thấy ranh giới thì lấy theo phía đối diện.
            val guess = edges[side]?.takeIf { it.guess }?.let { e -> found[side.opposite].takeIf { it > 0 } ?: e.at }
            (known.firstNotNullOfOrNull { trace(linesInside(r, side, found), it, assume = around) } ?: guess)?.let { found = found.with(side, it) }
        }
        return Frame(found, sure)
    }

    /**
     * Tìm khung trên ảnh thu nhỏ [small], rồi chỉnh từng cạnh theo ảnh gốc [width] x [height].
     * [region] đọc một vùng (trái, trên, phải, dưới) của ảnh gốc.
     */
    fun locate(small: Raster, width: Int, height: Int, region: (Int, Int, Int, Int) -> Raster): Frame {
        val frame = if (small.width == width) detect(small) else refine(small, width, height, region)
        return Frame(frame.insets, frame.sure, corner(width, height, frame.insets, region))
    }

    private fun refine(small: Raster, width: Int, height: Int, region: (Int, Int, Int, Int) -> Raster): Frame {
        val found = outerEdges(small)
        val ratio = width.toFloat() / small.width
        val rough = Side.entries.fold(Insets()) { all, side -> all.with(side, (found.insets[side] * ratio).roundToInt()) }
        val cuts = Side.entries.filter { rough[it] > 0 }.associateWith { side ->
            val spread = (ratio * 3).roundToInt() + 2
            // Dải lùi hẳn ra ngoài để có một đoạn nền khung làm chuẩn so sánh; khung phim thì phải thấy cả dãy lỗ.
            val from = if (Lines(small, side).holes != null) 0 else max(0, rough[side] - spread - 2 * THIN)
            val reach = reach(width, height, side)
            val lines = Lines(strip(width, height, rough, side, from, rough[side] + spread + RINGING + reach, region), side, strip = true)
            val at = seen(lines, min(lines.depth, rough[side] + spread + RINGING - from))
            // Không thấy cạnh rõ: lùi vào trong một chút để chắc chắn không sót vệt khung.
            if (at == null) Cut(rough[side] + ratio.roundToInt()) else deepen(lines, at, min(lines.depth, at + reach)).let { Cut(from + it.at, it.line) }
        }
        return Frame(level(cuts), found.sure)
    }

    /** Đi theo đường chéo từ góc khung vào, đếm số pixel còn mang màu khung. */
    private fun corner(w: Int, h: Int, i: Insets, region: (Int, Int, Int, Int) -> Raster): Int {
        if (Side.entries.any { i[it] < 3 }) return 0
        val size = min(w - i.left - i.right, h - i.top - i.bottom) / 25
        val depths = listOf(Side.Left, Side.Right).flatMap { x -> listOf(Side.Top, Side.Bottom).map { y -> x to y } }.map { (x, y) ->
            val l = if (x == Side.Left) i.left - 3 else w - i.right - size
            val t = if (y == Side.Top) i.top - 3 else h - i.bottom - size
            val r = region(l, t, l + size + 3, t + size + 3)
            val line = IntArray(size + 3) {
                r.argb[(if (y == Side.Top) it else r.height - 1 - it) * r.width + if (x == Side.Left) it else r.width - 1 - it]
            }
            val step = IntArray(size + 1) { differ(line[it], line[it + 2]) }
            val clear = max(14, step.max() / 2)
            (step.indexOfFirst { it >= clear }.takeIf { it >= 0 } ?: size) - 1
        }
        // Góc nào của ảnh trùng màu khung thì đếm dư, nên lấy số nhỏ nhất.
        return if (depths.min() <= 1) 0 else depths.min() + 3
    }

    /** Cạnh rõ nhất trong khoảng [radius] pixel quanh vị trí [around] của [side], dùng để hút khi kéo tay. */
    fun snap(w: Int, h: Int, around: Insets, side: Side, radius: Int, region: (Int, Int, Int, Int) -> Raster): Int? {
        val from = (around[side] - radius).coerceAtLeast(0)
        val lines = Lines(strip(w, h, around, side, from, around[side] + radius, region), side)
        return (1 until lines.depth).filter { lines.jump(it) >= TRIGGER }.maxByOrNull(lines::force)?.let { from + lines.settle(it) }
    }

    /** Phần ảnh từ độ sâu [from] tới [to] tính từ mép [side], giới hạn trong lòng khung [inside]. */
    private fun strip(w: Int, h: Int, inside: Insets, side: Side, from: Int, to: Int, region: (Int, Int, Int, Int) -> Raster): Raster {
        val l = inside.left; val t = inside.top; val r = w - inside.right; val b = h - inside.bottom
        val end = min(to, if (side.vertical) w else h)
        return when (side) {
            Side.Left -> region(from, t, end, b)
            Side.Right -> region(w - end, t, w - from, b)
            Side.Top -> region(l, from, r, end)
            Side.Bottom -> region(l, h - end, r, h - from)
        }
    }

    /** Các lớp trang trí bên trong khung chỉ được dày thêm chừng này. */
    private fun reach(w: Int, h: Int, side: Side) = max(12, (if (side.vertical) w else h) / 30)

    /** Khung đủ rõ để tự cắt khi quét cả thư viện, null nếu không. */
    fun obvious(r: Raster): Insets? {
        val frame = detect(r)
        val worthIt = Side.entries.any { frame.insets[it] * 100 >= min(r.width, r.height) }
        return frame.insets.takeIf { frame.sure && worthIt && holdsPhoto(r, it) }
    }

    /** Phần trong khung là ảnh chụp, không phải ảnh màn hình hay trang tài liệu (nền một màu phẳng tuyệt đối). */
    fun holdsPhoto(r: Raster, inside: Insets): Boolean {
        val shades = IntArray(1 shl 15)
        var flat = 0
        var total = 0
        for (y in inside.top until r.height - inside.bottom - 1) for (x in inside.left until r.width - inside.right - 1) {
            val p = y * r.width + x
            val c = r.argb[p]
            if (c == r.argb[p + 1] && c == r.argb[p + r.width]) flat++
            shades[(c shr 9 and 0x7C00) or (c shr 6 and 0x3E0) or (c shr 3 and 0x1F)]++
            total++
        }
        return total > 0 && !(flat >= total * 0.4f && shades.max() >= total * 0.3f)
    }

    private fun limit(r: Raster, side: Side) =
        ((if (side.vertical) r.width else r.height) * if (side == Side.Bottom) 0.45f else 0.25f).toInt()

    private fun linesInside(r: Raster, side: Side, i: Insets) =
        if (side.vertical) Lines(r, side, i.top, r.height - i.bottom) else Lines(r, side, i.left, r.width - i.right)

    /** Khung dày [at], cộng [line] pixel trang trí nằm sát ảnh. */
    private class Cut(val at: Int, val line: Int = 0)

    /** Đường kẻ quanh ảnh dày đều, nên cạnh nào đường kẻ chìm vào vùng tối của ảnh thì lấy theo cạnh thấy rõ. */
    private fun level(cuts: Map<Side, Cut>): Insets {
        val line = cuts.values.maxOfOrNull { it.line }?.takeIf { it <= THIN } ?: 0
        return cuts.entries.fold(Insets()) { all, (side, c) -> all.with(side, c.at + max(c.line, line)) }
    }

    /** Bóc tiếp các lớp trang trí mỏng nằm trong khung: đường kẻ, viền kép. */
    private fun deepen(lines: Lines, first: Int, end: Int): Cut {
        var at = first
        while (true) {
            // Hàng một màu suốt bề ngang là đường kẻ; nếu một màu mãi thì đó là vùng trơn của chính tấm ảnh.
            val run = (at until min(at + THIN + 1, end)).takeWhile { lines.paint(it) != null }.size
            at = if (run in 1..THIN && at + run < end && lines.jump(at + run) >= TRIGGER) at + run
            else seen(lines, end, at) ?: return Cut(first, at - first)
        }
    }

    /** Ranh giới nhìn thấy được; vị trí đoán chỉ đúng khi [lines] bắt đầu từ mép ảnh. */
    private fun seen(lines: Lines, limit: Int, start: Int = 0) = edge(lines, limit, start)?.takeIf { !it.guess }?.at

    private fun edge(lines: Lines, limit: Int, start: Int = 0): Edge? {
        var weak: Edge? = null
        val still = ArrayList<Float>()
        val even = arrayListOf(lines.unevenness(start))
        var i = start
        while (++i < limit) {
            val jump = lines.jump(i)
            if (jump >= TRIGGER && (start > 0 || i > (lines.holes?.last ?: 2))) {
                val near = i..min(i + RINGING, limit - 1)
                val peak = near.maxOf(lines::force)
                val at = near.first { lines.force(it) >= peak * 0.6f }
                val outside = (max(start + 1, i - 6) until i).map(lines::force).ifEmpty { listOf(0f) }.average().toFloat()
                val e = Edge(lines.settle(at), lines.force(at) / max(0.7f, outside) * lines.jump(at), quietest(still), quietest(even), lines.holes != null)
                val sharp = lines.sharp(at)
                if (e.strong && !sharp) break // đã đi vào tới ảnh mà không gặp khung
                if (e.strong && !((jump < 0.6f || e.film) && lines.resumes(i, i * 4 / 5))) return e
                if (e.noise > 0.5f) break
                if (sharp && e.weak && weak == null) weak = e
            }
            still += lines.jump(i, NOISE_STEP)
            even += lines.unevenness(i)
        }
        // Ảnh tối chìm vào nền phim thì đoán lề trong dày bằng lề ngoài.
        return if (start > 0) null else weak ?: lines.holes?.let { Edge(it.first + it.last + 1, 0f, 0f, 0f, true) }
    }

    /** Dấu vết của ranh giới quanh độ sâu [at], khi đã biết khung phải dày chừng đó. [assume]: không thấy vết vẫn nhận. */
    private fun trace(lines: Lines, at: Int, assume: Boolean): Int? {
        val best = (max(3, at - 2)..min(at + 2, lines.depth - 2)).maxByOrNull(lines::force) ?: return null
        val outside = 1 until best - 1
        // So với vạch mạnh nhất gần đó, vì lưới khối JPEG cũng tạo vạch mờ sau mỗi 8 hàng.
        val nearby = outside.toList().takeLast(18).maxOfOrNull(lines::force) ?: 0f
        val quiet = max(quietest(outside.map { lines.jump(it, NOISE_STEP) }), quietest(outside.map(lines::unevenness)))
        return when {
            quiet > 0.03f -> null
            // Mép khung chạy dài theo cạnh ảnh; mép của một vật trong ảnh chỉ chiếm một đoạn ngắn.
            lines.force(best) >= max(2f, 2 * nearby) && lines.jump(best, NOISE_STEP) >= 0.25f -> lines.settle(best)
            else -> at.takeIf { assume }
        }
    }

    /** Chữ và logo chỉ chiếm một phần thanh khung, nên lấy mức gợn của nhóm hàng yên nhất. */
    private fun quietest(values: List<Float>) = if (values.isEmpty()) 0f else values.sorted()[values.size * 3 / 10]

    /** Ranh giới mờ (ảnh tối trên khung tối): chỉ đoán khi phần còn lại đúng tỷ lệ ảnh chụp phổ biến. */
    private fun barByPhotoRatio(r: Raster): Int {
        if (PHOTO_RATIOS.any { abs(r.width / it / r.height - 1) < 0.01 }) return 0 // cả tấm đã đúng tỷ lệ ảnh chụp
        val lines = Lines(r, Side.Bottom)
        return PHOTO_RATIOS.map { r.height - (r.width / it).roundToInt() }
            .filter { it > r.height * 0.025f && it < limit(r, Side.Bottom) }
            .firstNotNullOfOrNull { trace(lines, it, assume = false) } ?: 0
    }

    private fun differ(a: Int, b: Int) =
        max(abs((a shr 16 and 255) - (b shr 16 and 255)), max(abs((a shr 8 and 255) - (b shr 8 and 255)), abs((a and 255) - (b and 255))))

    /** Các hàng (hoặc cột) song song với cạnh [side], đánh số từ mép ngoài vào. [strip]: [r] chỉ là dải sát khung chứ không phải cả ảnh. */
    private class Lines(private val r: Raster, side: Side, from: Int = 0, to: Int = -1, strip: Boolean = false) {
        val depth = if (side.vertical) r.width else r.height
        private val along = if (side.vertical) r.width else 1
        private val deeper = when (side) { Side.Top -> r.width; Side.Bottom -> -r.width; Side.Left -> 1; Side.Right -> -1 }
        private val origin = from * along + when (side) {
            Side.Top, Side.Left -> 0
            Side.Bottom -> (r.height - 1) * r.width
            Side.Right -> r.width - 1
        }

        /** Các điểm được xét, tính ở hàng ngoài cùng. */
        private var spots = IntArray(((if (to >= 0) to else if (side.vertical) r.height else r.width) - from).coerceAtLeast(1)) { origin + it * along }

        /** Dãy lỗ của khung kiểu cuộn phim, null nếu không có. */
        val holes = skipHoles(if (strip) depth else depth / 3)

        private fun differ(p: Int, q: Int) = FrameDetector.differ(r.argb[p], r.argb[q])

        /** Tỷ lệ điểm đổi màu giữa hàng [i] và hàng ngay bên ngoài nó. */
        fun jump(i: Int, step: Int = STEP) = spots.count { differ(it + i * deeper, it + (i - 1) * deeper) > step }.toFloat() / spots.size

        /** Mức đổi màu trung bình giữa hàng [i] và hàng ngay bên ngoài nó. */
        fun force(i: Int) = spots.sumOf { min(60, differ(it + i * deeper, it + (i - 1) * deeper)) }.toFloat() / spots.size

        /** Hàng [i] và hàng [j] khác màu nhau trung bình bao nhiêu. */
        private fun gap(i: Int, j: Int) = spots.sumOf { differ(it + i * deeper, it + j * deeper) }.toFloat() / spots.size

        /** Từ hàng [i] màu có đổi xong gọn trong một hai hàng như máy vẽ không. Chân trời, cạnh bàn thì nhòe dần qua nhiều hàng. */
        fun sharp(i: Int): Boolean {
            val end = min(i + 6, depth - 1)
            val step = (i until end).maxOfOrNull { gap(it - 1, it + 1) } ?: return true
            return step >= 0.45f * gap(i - 1, end)
        }

        /** Tỷ lệ điểm khác màu với điểm kế bên trên cùng hàng. */
        fun unevenness(i: Int) = (1 until spots.size).count { differ(spots[it] + i * deeper, spots[it - 1] + i * deeper) > NOISE_STEP }.toFloat() / spots.size

        private fun row(i: Int) = IntArray(spots.size) { r.argb[spots[it] + i * deeper] }

        private fun middle(row: IntArray) = listOf(16, 8, 0).sumOf { c -> row.map { it shr c and 255 }.sorted()[row.size / 2] shl c }

        /** Màu của hàng [i] nếu cả hàng chỉ có một màu. */
        fun paint(i: Int): Int? {
            val row = row(i)
            val color = middle(row)
            return color.takeIf { row.count { FrameDetector.differ(it, color) > 14 } <= row.size * 0.03f }
        }

        /**
         * Khung kiểu cuộn phim: tìm dãy lỗ trên nền một màu, rồi bỏ các cột có lỗ khỏi [spots].
         * Phần còn lại là một thanh trơn như mọi khung khác.
         */
        private fun skipHoles(limit: Int): IntRange? {
            val outer = row(1)
            val ground = middle(outer)
            if (outer.count { FrameDetector.differ(it, ground) > 30 } > outer.size * 0.2f) return null
            val clean = BooleanArray(spots.size) { true }
            var holes: IntRange? = null
            var rows = 0
            for (i in 2 until limit) {
                val row = row(i)
                val off = BooleanArray(row.size) { FrameDetector.differ(row[it], ground) > 30 }
                if (evenlySpaced(row, off)) {
                    holes = (holes?.first ?: i)..i
                    rows++
                    for (n in off.indices) if (off[n]) clean[n] = false
                } else if (if (holes == null) off.count { it } > off.size * 0.85f else i > holes.last + RINGING) break // đã vào tới ảnh, hoặc qua hết lỗ
            }
            if (holes == null || rows < 4 || rows < holes.count() * 0.6f) return null
            // Sát mép lỗ có nhiễu nén, nên chỉ giữ phần giữa hai lỗ.
            val edges = listOf(-1) + clean.indices.filter { !clean[it] } + clean.size
            spots = edges.zipWithNext().flatMap { (a, b) -> (a + 1 + (b - a) / 4 until b - (b - a) / 4).map { spots[it] } }.toIntArray()
            return holes
        }

        /** Hàng chỉ có những đoạn dài bằng nhau, cách đều nhau, cùng một màu. Chữ và ảnh chụp không như vậy. */
        private fun evenlySpaced(row: IntArray, off: BooleanArray): Boolean {
            if (off.count { it } < off.size * 0.15f) return false
            val runs = (1 until off.size).filter { off[it] != off[it - 1] }.zipWithNext() // hai đoạn ngoài cùng bị mép ảnh cắt nên không tính
            if (runs.size < 5) return false
            val (holes, gaps) = runs.partition { off[it.first] }
            val colors = holes.map { (a, b) -> row[(a + b) / 2] }
            return colors.all { FrameDetector.differ(it, colors[0]) <= 30 } &&
                listOf(holes, gaps).all { list -> list.map { (a, b) -> b - a }.let { it.min() >= 3 && it.max() - it.min() <= max(2, it.max() / 6) } }
        }

        /** Nền ngoài hàng [i] có hiện lại trong [ahead] hàng kế tiếp không; có nghĩa là vừa đi qua một dòng chữ. */
        fun resumes(i: Int, ahead: Int): Boolean {
            val before = (i - RINGING).coerceAtLeast(1) * deeper // xa chữ một chút để không dính nhiễu nén quanh chữ
            return (i + 3..min(i + ahead, depth - 1)).any { j -> spots.count { differ(it + j * deeper, it + before) <= 10 } >= spots.size * 0.75f }
        }

        /** Thu phóng có thể pha màu khung vào 1–2 hàng ảnh: đi tiếp cho tới hàng sạch. */
        fun settle(first: Int): Int {
            var d = first
            while (d < first + 2 && d + 1 < depth && blended(first - 1, d)) d++
            return d
        }

        /** Hàng [i] có phải màu trung gian giữa hàng khung [outer] và hàng ảnh kế tiếp không. */
        private fun blended(outer: Int, i: Int): Boolean {
            var mixed = 0
            var comparable = 0
            for (p in spots) {
                val o = r.argb[p + outer * deeper] shr 8 and 255
                val c = r.argb[p + i * deeper] shr 8 and 255
                val inner = r.argb[p + (i + 1) * deeper] shr 8 and 255
                if (abs(inner - o) <= 20) continue // quá giống nhau thì không kết luận được
                comparable++
                if ((c - o).toFloat() / (inner - o) in 0.1f..0.85f) mixed++
            }
            return comparable > spots.size / 10 && mixed > comparable * 0.6f
        }
    }
}
