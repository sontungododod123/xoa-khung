import java.util.Properties

plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}

// Thư mục dự án nằm trong OneDrive: đưa file build ra ngoài để không bị đồng bộ/khóa file.
// Khai báo trong local.properties: build.dir=C:/duong/dan
val local = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.reader()?.use(::load) }
local.getProperty("build.dir")?.let { dir -> allprojects { layout.buildDirectory = file("$dir/${project.name}") } }
