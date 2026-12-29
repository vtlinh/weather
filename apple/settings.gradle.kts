pluginManagement {
    repositories {
        // Google's mirror of Maven Central, first because Central refuses busy CI addresses (HTTP 429).
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    // The Kotlin compiler for Apple comes from Maven too, through a repository the plugin adds itself.
    repositoriesMode = RepositoriesMode.PREFER_PROJECT
    repositories {
        maven("https://maven-central.storage-download.googleapis.com/maven2")
        mavenCentral()
    }
}

rootProject.name = "weather-apple"
