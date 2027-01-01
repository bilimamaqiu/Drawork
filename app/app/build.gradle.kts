plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("jacoco")
}

android {
    namespace = "com.dra.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.dra.app.open"
        minSdk = 26
        targetSdk = 35
        versionName = "1.4.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = (project.findProperty("overrideVersionCode") as? String)?.toIntOrNull()
            ?: versionName!!.split('.').let { p ->
                fun seg(i: Int): Int = (p.getOrNull(i) ?: "0")
                    .substringBefore('-')
                    .substringBefore('+')
                    .takeWhile { it.isDigit() }
                    .ifEmpty { "0" }
                    .toInt()
                seg(0) * 10000 + seg(1) * 100 + seg(2)
            }
        resourceConfigurations += listOf("zh", "en")
    }

    val requestedTasks = gradle.startParameter.taskNames
    val abiArm64Only = project.hasProperty("abiArm64Only") ||
        (requestedTasks.any { Regex("^(assemble|bundle|package)Full", RegexOption.IGNORE_CASE).containsMatchIn(it.substringAfterLast(':')) } &&
            requestedTasks.none { Regex("^(assemble|bundle|package)Lite", RegexOption.IGNORE_CASE).containsMatchIn(it.substringAfterLast(':')) })

    flavorDimensions += "edition"
    productFlavors {
        create("lite") {
            dimension = "edition"
            buildConfigField("boolean", "IS_FULL_EDITION", "false")
            buildConfigField("String", "EDITION_NAME", "\"lite\"")
            buildConfigField("String", "EDITION_BADGE_ZH", "\"Lite 轻量版\"")
            buildConfigField("String", "EDITION_BADGE_EN", "\"Lite\"")
        }
        create("full") {
            dimension = "edition"
            buildConfigField("boolean", "IS_FULL_EDITION", "true")
            buildConfigField("String", "EDITION_NAME", "\"full\"")
            buildConfigField("String", "EDITION_BADGE_ZH", "\"Full 全内置版\"")
            buildConfigField("String", "EDITION_BADGE_EN", "\"Full All-in-One\"")
        }
    }

    sourceSets {
        getByName("full").jniLibs.srcDirs("src/full/jniLibs")
    }

    // 开源双版拆分：Lite 输出 arm64-v8a / x86_64 / universal；Full 全内置版专注 arm64-v8a 真机包
    splits {
        abi {
            isEnable = true
            reset()
            if (abiArm64Only) {
                include("arm64-v8a")
                isUniversalApk = false
            } else {
                include("arm64-v8a", "x86_64")
                isUniversalApk = true
            }
        }
    }

    signingConfigs {
        create("dra") {
            val ks = System.getenv("ANDROID_KEYSTORE_PATH") ?: System.getenv("DW_APK_STORE")
            if (!ks.isNullOrEmpty() && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                    ?: System.getenv("DW_APK_PASS")
                    ?: System.getenv("DW_APK_PASS_FILE")?.let { file(it).readText().trim() }
                    ?: ""
                keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: System.getenv("DW_APK_ALIAS") ?: "drawork"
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
            val ks = System.getenv("ANDROID_KEYSTORE_PATH") ?: System.getenv("DW_APK_STORE")
            if (!ks.isNullOrEmpty() && file(ks).exists()) signingConfig = signingConfigs.getByName("dra")
        }
        getByName("debug") {
            applicationIdSuffix = ".debug"
            enableUnitTestCoverage = project.hasProperty("enableCoverage") ||
                gradle.startParameter.taskNames.any { it.contains("jacoco", ignoreCase = true) }
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    packaging {
        jniLibs {
            useLegacyPackaging = true
            excludes += listOf("**/armeabi-v7a/**", "**/x86/**")
            pickFirsts += listOf("**/libc++_shared.so")
        }
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1,*.SF,*.RSA,*.DSA,DEPENDENCIES}"
    }
    androidResources {
        noCompress += listOf("xz", "gz", "tgz")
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
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Embedded local runtimes (JGit + Javet Node.js v26 + CameraX / MLKit QR + Sherpa-ONNX offline ASR)
    implementation("org.eclipse.jgit:org.eclipse.jgit:5.13.5.202508271544-r")
    implementation("com.caoccao.javet:javet-node-android:6.0.2")
    implementation(files("libs/sherpa-onnx-2.0.3.aar"))
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")
    implementation("com.google.mlkit:barcode-scanning:17.3.0")

    // Pure-JVM XZ decompression for Debian ARM64 proot rootfs installation
    implementation("org.tukaani:xz:1.10")

    // Shizuku binder IPC for Tier 2 VirtualDisplay phone-use (Android 11-17 wireless debugging UID shell)
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")

    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

jacoco {
    toolVersion = "0.8.12"
}

tasks.register<org.gradle.testing.jacoco.tasks.JacocoReport>("jacocoUnitTestReport") {
    dependsOn("testLiteDebugUnitTest")
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
    val excludes = listOf(
        "**/R.class",
        "**/R$*.class",
        "**/BuildConfig.*",
        "**/Manifest*.*",
        "**/*Test*.*"
    )
    val ktTree = fileTree(layout.buildDirectory.dir("tmp/kotlin-classes/liteDebug")) {
        exclude(excludes)
    }
    sourceDirectories.setFrom(files("src/main/java"))
    classDirectories.setFrom(files(ktTree))
    executionData.setFrom(
        fileTree(layout.buildDirectory) {
            include(
                "outputs/unit_test_code_coverage/liteDebugUnitTest/testLiteDebugUnitTest.exec",
                "jacoco/testLiteDebugUnitTest.exec"
            )
        }
    )
}

tasks.register("jacocoVerifyThresholds") {
    dependsOn("jacocoUnitTestReport")
    group = "verification"
    description = "Fails the build if JaCoCo line coverage drops below minimum release gates (harness >= 60%, data/local >= 65%)."
    doLast {
        val xmlFile = layout.buildDirectory.file("reports/jacoco/jacocoUnitTestReport/jacocoUnitTestReport.xml").get().asFile
        if (!xmlFile.isFile) {
            throw GradleException("Missing JaCoCo XML report: ${xmlFile.absolutePath}")
        }
        val factory = javax.xml.parsers.DocumentBuilderFactory.newInstance().apply {
            setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        }
        val doc = factory.newDocumentBuilder().parse(xmlFile)
        val thresholds = mapOf(
            "com/dra/app/harness" to 0.60,
            "com/dra/app/data/local" to 0.65
        )
        val pkgs = doc.getElementsByTagName("package")
        val seen = mutableMapOf<String, Double>()
        for (i in 0 until pkgs.length) {
            val pkg = pkgs.item(i) as org.w3c.dom.Element
            val pkgName = pkg.getAttribute("name")
            if (pkgName !in thresholds) continue
            val children = pkg.childNodes
            for (j in 0 until children.length) {
                val child = children.item(j)
                if (child is org.w3c.dom.Element && child.tagName == "counter" && child.getAttribute("type") == "LINE") {
                    val missed = child.getAttribute("missed").toDouble()
                    val covered = child.getAttribute("covered").toDouble()
                    val ratio = if (missed + covered > 0.0) covered / (missed + covered) else 0.0
                    seen[pkgName] = ratio
                }
            }
        }
        val failures = mutableListOf<String>()
        for ((pkgName, minRatio) in thresholds) {
            val actual = seen[pkgName] ?: 0.0
            logger.lifecycle("JaCoCo gate: $pkgName line coverage = ${"%.2f".format(actual * 100.0)}% (min ${"%.0f".format(minRatio * 100.0)}%)")
            if (actual < minRatio) {
                failures += "$pkgName line coverage ${"%.2f".format(actual * 100.0)}% < required ${"%.0f".format(minRatio * 100.0)}%"
            }
        }
        if (failures.isNotEmpty()) {
            throw GradleException("JaCoCo coverage gate FAILED:\n - " + failures.joinToString("\n - "))
        }
    }
}
