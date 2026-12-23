pluginManagement {
    repositories {
        google()
        // Google's mirror of Maven Central, first because Central refuses busy CI addresses (HTTP 429).
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        google()
        // Google's mirror of Maven Central, first because Central refuses busy CI addresses (HTTP 429).
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
    }
}

rootProject.name = "weather"
include(":app")
