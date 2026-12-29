@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.xoakhung.app.core

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSProcessInfo
import platform.Foundation.dataWithContentsOfFile
import platform.posix.memcpy

actual fun repoFile(path: String): ByteArray {
    val data = NSData.dataWithContentsOfFile("${NSProcessInfo.processInfo.environment["XK_REPO"]}/$path")!!
    return ByteArray(data.length.toInt()).also { it.usePinned { p -> memcpy(p.addressOf(0), data.bytes, data.length) } }
}
actual fun record(path: String, text: String) = false
