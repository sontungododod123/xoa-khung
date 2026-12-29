package com.xoakhung.app.core

import java.io.File

private val repo = File(System.getenv("XK_REPO"))
actual fun repoFile(path: String) = repo.resolve(path).readBytes()
actual fun record(path: String, text: String) = (System.getenv("XK_RECORD") != null).also { if (it) repo.resolve(path).writeText(text) }
