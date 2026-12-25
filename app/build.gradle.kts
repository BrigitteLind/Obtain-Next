import org.gradle.api.GradleException

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.bikram.obtainnext"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "dev.bikram.obtainnext"
        minSdk = 26
        targetSdk = 37
        // Debug 的固定版本，也是 v4 发布线的下限（与 scripts/release-version.sh 的
        // BASELINE_SEQ 对应）。Release 不使用这两个固定值，而是在构建时由标签账本分配，
        // 见下方 androidComponents 与 docs/RELEASE.md。
        versionCode = 30001
        versionName = "v4"
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    // A build without a release identity must never be signed with the debug key.
    val signingEnv = listOf("STORE_FILE", "STORE_PASSWORD", "KEY_ALIAS", "KEY_PASSWORD")
        .associateWith { providers.environmentVariable("OBTAINX_$it").orNull }
    if (signingEnv.values.any { it != null }) {
        require(signingEnv.values.all { !it.isNullOrBlank() }) {
            "Incomplete OBTAINX signing environment. See docs/RELEASE.md."
        }
        signingConfigs.create("release") {
            storeFile = rootProject.file(signingEnv.getValue("STORE_FILE")!!)
            storePassword = signingEnv.getValue("STORE_PASSWORD")
            keyAlias = signingEnv.getValue("KEY_ALIAS")
            keyPassword = signingEnv.getValue("KEY_PASSWORD")
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// --- Release 自动版本 --------------------------------------------------------------------
// 只有 release variant 的产物元数据会被替换为 scripts/release-version.sh 分配的值。
// Provider 由 AGP 在 release 任务真正执行、读取产物版本时才求值（配置期/`assembleDebug`
// 不会触发分配）；同一 Gradle 调用内缓存结果，保证 versionName 与 versionCode 来自同一次
// 分配。未设置 OBTAINX_RELEASE_TAG 时会新分配一个只增不复用的 Git 标签；build-release.sh
// 会预先分配并通过该环境变量传入，Gradle 只解析、不再二次分配。详见 docs/RELEASE.md。
val releaseVersionScript = rootProject.file("scripts/release-version.sh")
val releaseVersionOverride: String? = providers.environmentVariable("OBTAINX_RELEASE_TAG").orNull
    ?.trim()
    ?.takeIf { it.isNotEmpty() }
val releaseVersionLock = Any()
var releaseVersionCache: Pair<String, Int>? = null

fun runReleaseVersionScript(vararg args: String): String {
    if (!releaseVersionScript.isFile) {
        throw GradleException("找不到 Release 版本分配脚本：${releaseVersionScript.absolutePath}")
    }
    val command = listOf("bash", releaseVersionScript.absolutePath) + args
    val process = ProcessBuilder(command)
        .directory(releaseVersionScript.parentFile.parentFile)
        .redirectErrorStream(true)
        .start()
    val output = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    val exitCode = process.waitFor()
    if (exitCode != 0) {
        throw GradleException(
            "Release 版本分配失败（scripts/release-version.sh ${args.joinToString(" ")}，exit=$exitCode）：\n$output".trimEnd()
        )
    }
    return output
}

fun resolveReleaseVersion(): Pair<String, Int> {
    synchronized(releaseVersionLock) {
        releaseVersionCache?.let { return it }
        val args = if (releaseVersionOverride != null) {
            arrayOf("resolve", "--tag", releaseVersionOverride)
        } else {
            arrayOf("allocate", "--trigger", "gradle")
        }
        val output = runReleaseVersionScript(*args)
        val metadata = output.lineSequence()
            .mapNotNull { line ->
                val separator = line.indexOf('=')
                if (separator > 0) line.substring(0, separator) to line.substring(separator + 1) else null
            }
            .toMap()
        val versionName = metadata["versionName"]
        val versionCode = metadata["versionCode"]?.toIntOrNull()
        if (versionName.isNullOrBlank() || versionCode == null || versionCode <= 0) {
            throw GradleException("scripts/release-version.sh 输出缺少有效的 versionName/versionCode：\n$output")
        }
        val resolved = versionName to versionCode
        releaseVersionCache = resolved
        return resolved
    }
}

androidComponents {
    onVariants { variant ->
        if (variant.buildType == "release") {
            val allocatedName = provider { resolveReleaseVersion().first }
            val allocatedCode = provider { resolveReleaseVersion().second }
            variant.outputs.forEach { output ->
                output.versionName.set(allocatedName)
                output.versionCode.set(allocatedCode)
            }
        }
    }
}

dependencies {
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.work:work-runtime:2.10.5")

    val miuix = "0.9.5-rc06"
    implementation("top.yukonga.miuix.kmp:miuix-ui:$miuix")
    implementation("top.yukonga.miuix.kmp:miuix-preference:$miuix")
    implementation("top.yukonga.miuix.kmp:miuix-icons-symbol:$miuix")
    implementation("top.yukonga.miuix.kmp:miuix-nav:$miuix")
    implementation("top.yukonga.miuix.kmp:miuix-squircle:$miuix")
    implementation("top.yukonga.miuix.kmp:miuix-blur:$miuix")
    implementation("top.yukonga.miuix.kmp:miuix-glass:$miuix")
    implementation("org.jetbrains.kotlinx:kotlinx-collections-immutable:0.5.2")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Shizuku privileged installer: `api` supplies the binder/listeners, `aidl` the service
    // interface used to spawn `pm install`, and `provider` the ShizukuProvider manifest entry.
    val shizuku = "13.1.5"
    implementation("dev.rikka.shizuku:api:$shizuku")
    implementation("dev.rikka.shizuku:provider:$shizuku")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}
