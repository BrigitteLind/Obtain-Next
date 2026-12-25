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
