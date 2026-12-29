// Đóng gói lõi dùng chung (app/src/main/java/.../core) thành thư viện cho iPhone. Bản cho iPhone chỉ dựng được trên máy Mac;
// trên Windows chạy được: gradlew -p ios/Core jvmTest
import java.util.Properties
import org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest

plugins { kotlin("multiplatform") version "2.4.21" }

val repo = rootDir.resolve("../..").canonicalFile
val local = Properties().apply { repo.resolve("local.properties").takeIf { it.exists() }?.reader()?.use(::load) }
local.getProperty("build.dir")?.let { layout.buildDirectory = file("$it/ios-core") }

kotlin {
    jvm() // chỉ để so kết quả với bản iPhone
    linuxX64() // cùng bộ sinh mã với iPhone nhưng chạy được trên máy Linux, bắt lỗi sớm
    listOf(iosArm64(), iosSimulatorArm64()).forEach { it.binaries.framework { baseName = "XoaKhungCore"; isStatic = true } }
    sourceSets {
        commonMain { kotlin.srcDir(repo.resolve("app/src/main/java/com/xoakhung/app/core")) }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

tasks.withType<Test>().configureEach { environment("XK_REPO", repo.path) }
tasks.withType<KotlinNativeTest>().configureEach { environment("XK_REPO", repo.path); environment("SIMCTL_CHILD_XK_REPO", repo.path) }
