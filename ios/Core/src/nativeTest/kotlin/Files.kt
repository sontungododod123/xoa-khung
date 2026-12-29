@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xoakhung.app.core

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.toKString
import kotlinx.cinterop.usePinned
import platform.posix.fclose
import platform.posix.fopen
import platform.posix.fread
import platform.posix.getenv

actual fun repoFile(path: String): ByteArray {
    val file = fopen("${getenv("XK_REPO")!!.toKString()}/$path", "rb") ?: error("Không mở được $path")
    val all = ByteArray(8 shl 20)
    val size = all.usePinned { fread(it.addressOf(0), 1.convert(), all.size.convert(), file) }
    fclose(file)
    return all.copyOf(size.toInt())
}
actual fun record(path: String, text: String) = false
