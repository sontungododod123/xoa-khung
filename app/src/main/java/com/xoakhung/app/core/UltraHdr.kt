package com.xoakhung.app.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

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
        </rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta>""".trimIndent()).toByteArray()

    /** Mục lục MPF cho hai ảnh; kích thước và vị trí thật do [join] điền sau. */
    fun index(): ByteArray = ByteBuffer.allocate(ENTRIES + 32)
        .put("MPF\u0000MM".toByteArray()).putShort(42).putInt(8)
        .putShort(3)
        .putShort(0xB000.toShort()).putShort(7).putInt(4).put("0100".toByteArray())
        .putShort(0xB001.toShort()).putShort(4).putInt(1).putInt(2)
        .putShort(0xB002.toShort()).putShort(7).putInt(32).putInt(ENTRIES - HEADER)
        .putInt(0)
        .putInt(0x030000).array() // ảnh đầu là ảnh chính, các số còn lại để 0

    /** Nối hai ảnh, điền kích thước và vị trí thật vào mục lục nằm ở [index]. */
    fun join(main: ByteArray, index: Int, gainMap: ByteArray): ByteArray {
        ByteBuffer.wrap(main).run {
            putInt(index + ENTRIES + 4, main.size)
            putInt(index + ENTRIES + 20, gainMap.size)
            putInt(index + ENTRIES + 24, main.size - index - HEADER)
        }
        return main + gainMap
    }

    /** Đọc mục lục MPF: (vị trí, kích thước) của từng ảnh. */
    fun images(segment: ByteArray): List<Pair<Int, Int>> {
        val b = ByteBuffer.wrap(segment, HEADER, segment.size - HEADER).slice()
        b.order(if (segment[HEADER].toInt() == 'I'.code) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        val ifd = b.getInt(4)
        for (i in 0 until b.getShort(ifd)) {
            val p = ifd + 2 + i * 12
            if (b.getShort(p).toInt() and 0xFFFF == 0xB002) {
                val from = b.getInt(p + 8)
                return List(b.getInt(p + 4) / 16) { b.getInt(from + it * 16 + 8) to b.getInt(from + it * 16 + 4) }
            }
        }
        return emptyList()
    }
}
