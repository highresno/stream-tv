plugins {
    // Android plugins are applied in :app only, so the pure-Kotlin core builds without the Android SDK.
    alias(libs.plugins.kotlin.jvm) apply false
}
