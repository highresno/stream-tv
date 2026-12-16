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
// `-PcoreOnly` builds and tests only the pure Kotlin core.
if (!providers.gradleProperty("coreOnly").isPresent) include(":app")
