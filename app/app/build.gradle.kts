plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.dra.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.dra.app.open"
        minSdk = 26
        targetSdk = 35
        versionName = "0.2.1"
        versionCode = versionName!!.split('.').let { p ->
            p[0].toInt() * 10000 + (p.getOrNull(1) ?: "0").toInt() * 100 + (p.getOrNull(2) ?: "0").toInt()
        }
        resourceConfigurations += listOf("zh", "en")
        // 开源完整包：恢复 arm64-v8a + x86_64 双 64 位架构完整原生工具运行库（CPython / Node / JGit / Sherpa-ONNX）
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    signingConfigs {
        create("dra") {
            val ks = System.getenv("DW_APK_STORE")
            if (!ks.isNullOrEmpty() && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("DW_APK_PASS")
                    ?: file(System.getenv("DW_APK_PASS_FILE")).readText().trim()
                keyAlias = System.getenv("DW_APK_ALIAS") ?: "dra"
                keyPassword = storePassword
            }
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val ks = System.getenv("DW_APK_STORE")
            if (!ks.isNullOrEmpty() && file(ks).exists()) signingConfig = signingConfigs.getByName("dra")
        }
        getByName("debug") { applicationIdSuffix = ".debug" }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    lint { checkReleaseBuilds = false; abortOnError = false }
    packaging {
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += listOf("**/libc++_shared.so")
        }
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1,*.SF,*.RSA,*.DSA,DEPENDENCIES}"
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Embedded local runtimes (JGit + Javet Node.js v26 + CameraX / MLKit QR + Sherpa-ONNX offline ASR)
    implementation("org.eclipse.jgit:org.eclipse.jgit:5.13.5.202508271544-r")
    implementation("com.caoccao.javet:javet-node-android:6.0.2")
    implementation(files("libs/sherpa-onnx-2.0.3.aar"))
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
