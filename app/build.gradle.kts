import java.util.Properties

plugins {
    id("com.android.application")
    // Kotlin is built into Android Gradle plugin 9 — no org.jetbrains.kotlin.android here.
}

// Your own release key (optional). Put it in keystore.properties next to settings.gradle.kts
// (never upload that file or the key), or set TWIN_KEYSTORE_* environment variables (GitHub secrets).
// Without a key, release builds are signed with the debug key as before.
val keyProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun keyValue(prop: String, env: String): String? =
    (keyProps.getProperty(prop) ?: System.getenv(env))?.takeIf { it.isNotBlank() }
val keyStorePath = keyValue("storeFile", "TWIN_KEYSTORE_FILE")
val hasReleaseKey = keyStorePath?.let { rootProject.file(it).exists() } == true

android {
    namespace = "com.twin.launcher"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.twin.launcher"
        minSdk = 30          // Android 11+ (the Thor runs Android 13)
        targetSdk = 36
        versionCode = 119
        versionName = "1.2.1"
    }

    signingConfigs {
        if (hasReleaseKey) create("release") {
            storeFile = rootProject.file(keyStorePath!!)
            storePassword = keyValue("storePassword", "TWIN_KEYSTORE_PASSWORD")
            keyAlias = keyValue("keyAlias", "TWIN_KEY_ALIAS")
            keyPassword = keyValue("keyPassword", "TWIN_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            // Small + fast: shrink code and unused resources.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Your release key if one is set up (see above), otherwise the debug key.
            signingConfig = signingConfigs.getByName(if (hasReleaseKey) "release" else "debug")
        }
    }

    // The app itself is Java 17 bytecode (what Android runs). The BUILD runs on Java 25.
    // Kotlin's jvmTarget follows targetCompatibility automatically with built-in Kotlin.
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// No AndroidX, no Compose, no image libraries: only the Kotlin standard library (added automatically).
dependencies { }
