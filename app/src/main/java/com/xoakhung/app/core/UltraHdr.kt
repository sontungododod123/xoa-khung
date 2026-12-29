package com.xoakhung.app.core

/**
 * Phần vỏ của ảnh Ultra HDR: ảnh JPEG thường, nối đuôi là một JPEG nhỏ ghi độ sáng (gain map).
 * Hai chỗ trỏ tới ảnh thứ hai: gói XMP ghi độ dài, và mục lục MPF ghi vị trí.
 */
internal object UltraHdr {
    const val ISO = "urn:iso:std:iso:ts:21496:-1"
    /** Mọi vị trí trong mục lục MPF được tính từ sau chữ ký 4 byte "MPF" + 0. */
    const val HEADER = 4
    private const val XMP = "http://ns.adobe.com/xap/1.0/\u0000"
    private const val ENTRIES = HEADER + 50

    fun container(gainMapSize: Int): ByteArray = (XMP + """
        <x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description
        xmlns:Container="http://ns.google.com/photos/1.0/container/" xmlns:Item="http://ns.google.com/photos/1.0/container/item/"
        xmlns:hdrgm="http://ns.adobe.com/hdr-gain-map/1.0/" hdrgm:Version="1.0"><Container:Directory><rdf:Seq>
        <rdf:li rdf:parseType="Resource"><Container:Item Item:Semantic="Primary" Item:Mime="image/jpeg"/></rdf:li>
        <rdf:li rdf:parseType="Resource"><Container:Item Item:Semantic="GainMap" Item:Mime="image/jpeg" Item:Length="$gainMapSize"/></rdf:li>
        </rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>""".trimIndent()).encodeToByteArray()

    /** Mục lục MPF cho hai ảnh; kích thước và vị trí thật do [join] điền sau. */
    fun index(): ByteArray = "MPF\u0000MM".encodeToByteArray().copyOf(ENTRIES + 32).also {
        val b = Numbers(it, HEADER, little = false)
        b.putShort(2, 42); b.putInt(4, 8); b.putShort(8, 3)
        fun entry(at: Int, tag: Int, type: Int, count: Int, value: Int) { b.putShort(at, tag); b.putShort(at + 2, type); b.putInt(at + 4, count); b.putInt(at + 8, value) }
        entry(10, 0xB000, 7, 4, 0x30313030) // "0100"
        entry(22, 0xB001, 4, 1, 2)
        entry(34, 0xB002, 7, 32, ENTRIES - HEADER)
        b.putInt(ENTRIES - HEADER, 0x030000) // ảnh đầu là ảnh chính, các số còn lại để 0
    }

    /** Nối hai ảnh, điền kích thước và vị trí thật vào mục lục nằm ở [index]. */
    fun join(main: ByteArray, index: Int, gainMap: ByteArray): ByteArray {
        Numbers(main, 0, little = false).run {
            putInt(index + ENTRIES + 4, main.size)
            putInt(index + ENTRIES + 20, gainMap.size)
            putInt(index + ENTRIES + 24, main.size - index - HEADER)
        }
        return main + gainMap
    }

    /** Đọc mục lục MPF: (vị trí, kích thước) của từng ảnh. */
    fun images(segment: ByteArray): List<Pair<Int, Int>> {
        val b = Numbers(segment, HEADER, little = segment[HEADER].toInt() == 'I'.code)
        val ifd = b.int(4)
        for (i in 0 until b.short(ifd)) {
            val p = ifd + 2 + i * 12
            if (b.short(p) == 0xB002) {
                val from = b.int(p + 8)
                return List(b.int(p + 4) / 16) { b.int(from + it * 16 + 8) to b.int(from + it * 16 + 4) }
            }
        }
        return emptyList()
    }
}
