import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val tmdbToken: String = (System.getenv("TMDB_TOKEN") ?: providers.gradleProperty("tmdbToken").orNull ?: "").trim()
val openSubtitlesKey: String = (System.getenv("OPENSUBTITLES_API_KEY") ?: providers.gradleProperty("openSubtitlesKey").orNull ?: "").trim()
val keystorePath: String? = System.getenv("SIGNING_KEYSTORE_PATH")
// Update channel: builds from main are Stable, everything else is Experimental (a separate app next to Stable).
val updateChannel: String = System.getenv("UPDATE_CHANNEL") ?: "experimental"
fun quoted(v: String) = "\"" + v.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

android {
    namespace = "no.highres.streamtv"
    compileSdk = 35

    defaultConfig {
        applicationId = "no.highres.streamtv"
        minSdk = 26
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        buildConfigField("String", "TMDB_TOKEN", "\"$tmdbToken\"")
        buildConfigField("String", "OPENSUBTITLES_API_KEY", quoted(openSubtitlesKey))
        buildConfigField("String", "CHANNEL", quoted(updateChannel))
        buildConfigField("String", "GIT_SHA", quoted(System.getenv("GITHUB_SHA") ?: "local"))
        buildConfigField("String", "GIT_SUBJECT", quoted(System.getenv("GIT_SUBJECT") ?: "Local build"))
        buildConfigField("long", "GIT_TIME", (System.getenv("GIT_TIME") ?: "0") + "L")
        buildConfigField("String", "STABLE_PACKAGE", quoted("no.highres.streamtv"))
        buildConfigField("String", "EXPERIMENTAL_PACKAGE", quoted("no.highres.streamtv.experimental"))
        if (updateChannel != "stable") applicationIdSuffix = ".experimental"
        manifestPlaceholders["appLabel"] = if (updateChannel == "stable") "Stream TV" else "Stream TV Exp"
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    signingConfigs {
        if (keystorePath != null) {
            create("shared") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("SIGNING_PASSWORD")
                keyAlias = "streamtv"
                keyPassword = System.getenv("SIGNING_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("shared") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += listOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF", "META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":core"))
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.bouncycastle)
    implementation(libs.jmdns)
    implementation(libs.ffmpeg.kit)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)
    implementation(libs.coil.network)
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.media3.session)
    implementation(libs.media3.common)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.exoplayer.hls)
    implementation(libs.media3.exoplayer.dash)
    implementation(libs.media3.ui)
    implementation(libs.media3.ffmpeg.decoder)
}
