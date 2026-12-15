pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "streamtv"
include(":core")
// `-PcoreOnly` builds and tests the pure Kotlin core without an Android SDK.
if (!providers.gradleProperty("coreOnly").isPresent) include(":app")
