import java.util.Properties

plugins {
    id("com.android.application")
    id("kotlin-android")
    // The Flutter Gradle Plugin must be applied after the Android and Kotlin Gradle plugins.
    id("dev.flutter.flutter-gradle-plugin")
}

// Release signing comes from android/key.properties (local, never committed)
// or AIR_RELAY_* environment variables (CI). Without either, release builds
// fall back to the debug key and must not be distributed.
val releaseKey = Properties().apply {
    rootProject.file("key.properties").takeIf { it.isFile }?.inputStream()?.use(::load)
}
fun releaseSetting(name: String, env: String): String? =
    releaseKey.getProperty(name) ?: System.getenv(env)

android {
    namespace = "dev.airpulse.fitbit_air_example"
    compileSdk = flutter.compileSdkVersion
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }


    defaultConfig {
        // Move Nudge fork (ADR 0001): its own ID, which the Google Health OAuth client is bound to.
        // Upstream Air Relay: "dev.airpulse.airrelay".
        applicationId = "com.movenudge.app"
        minSdk = flutter.minSdkVersion
        targetSdk = flutter.targetSdkVersion
        versionCode = flutter.versionCode
        versionName = flutter.versionName
    }

    signingConfigs {
        create("release") {
            releaseSetting("storeFile", "AIR_RELAY_KEYSTORE")?.let { path ->
                storeFile = file(path)
                storePassword = releaseSetting("storePassword", "AIR_RELAY_KEYSTORE_PASSWORD")
                keyAlias = releaseSetting("keyAlias", "AIR_RELAY_KEY_ALIAS")
                keyPassword = releaseSetting("keyPassword", "AIR_RELAY_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8: shrink and optimise code and resources (also Flutter's default).
            isMinifyEnabled = true
            isShrinkResources = true
            val release = signingConfigs.getByName("release")
            signingConfig = if (release.storeFile != null) release else signingConfigs.getByName("debug")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

flutter {
    source = "../.."
}

dependencies {
    // Move Nudge
    implementation(project(":engine"))
    implementation("com.google.android.gms:play-services-auth:21.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("androidx.annotation:annotation:1.9.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
