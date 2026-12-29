import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.isFile) {
        f.inputStream().use { load(it) }
    }
}

val releaseStoreFilePath = localProps.getProperty("RELEASE_STORE_FILE")?.trim().orEmpty()
val releaseStorePassword = localProps.getProperty("RELEASE_STORE_PASSWORD")?.trim().orEmpty()
val releaseKeyAlias = localProps.getProperty("RELEASE_KEY_ALIAS")?.trim().orEmpty()
val releaseKeyPassword = localProps.getProperty("RELEASE_KEY_PASSWORD")?.trim().orEmpty()
val hasReleaseSigning = releaseStoreFilePath.isNotEmpty() &&
    releaseStorePassword.isNotEmpty() &&
    releaseKeyAlias.isNotEmpty() &&
    releaseKeyPassword.isNotEmpty() &&
    rootProject.file(releaseStoreFilePath).isFile

android {
    namespace = "com.yiyinji.player"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.yiyinji.player"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseStoreFilePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            ndk {
                abiFilters += listOf("arm64-v8a", "x86_64")
            }
        }
        release {
            isMinifyEnabled = false
            ndk {
                abiFilters += listOf("arm64-v8a")
            }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    packaging {
        resources {
            excludes += setOf(
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/license.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/notice.txt",
                "META-INF/ASL2.0",
            )
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")

    val media3Version = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3Version")
    implementation("androidx.media3:media3-session:$media3Version")
    implementation("androidx.media3:media3-datasource-okhttp:$media3Version")
    implementation("androidx.media3:media3-ui:$media3Version")

    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("io.coil-kt:coil-compose:2.7.0")

    val sherpaAar = file("libs/sherpa-onnx.aar")
    if (sherpaAar.exists()) {
        implementation(files(sherpaAar))
    }

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}

fun syncRootApk(variant: String) {
    val ver = android.defaultConfig.versionName ?: "0.0.0"
    val srcApk = layout.buildDirectory.file("outputs/apk/$variant/app-$variant.apk").get().asFile
    if (!srcApk.exists()) return
    val rootDir = rootProject.projectDir
    rootDir.listFiles { f ->
        f.isFile && f.name.endsWith("-$variant.apk")
    }?.forEach { it.delete() }
    val destApk = File(rootDir, "译音姬-v$ver-$variant.apk")
    srcApk.copyTo(destApk, overwrite = true)
    logger.lifecycle("Synced root APK -> ${destApk.name}")
}

afterEvaluate {
    tasks.findByName("assembleDebug")?.doLast { syncRootApk("debug") }
    tasks.findByName("assembleRelease")?.doLast { syncRootApk("release") }
}
