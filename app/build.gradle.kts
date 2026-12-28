plugins {
    id("com.android.application")
}

// Every CI run counts up, so a newer build always installs over an older one.
val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1

val screenshots = file("build/screenshots")

android {
    namespace = "vu.linh.weather"
    compileSdk = 36

    defaultConfig {
        applicationId = "vu.linh.weather"
        minSdk = 31
        targetSdk = 36
        versionCode = buildNumber
        versionName = "1.$buildNumber"
    }

    // Android installs an update only when its signature matches the installed app's, and each
    // CI runner starts empty, so the key is committed. It protects nothing but this app's updates.
    signingConfigs {
        create("shared") {
            storeFile = rootProject.file("signing.p12")
            storeType = "PKCS12"
            storePassword = "weather"
            keyAlias = "weather"
            keyPassword = "weather"
        }
    }

    buildTypes {
        configureEach {
            signingConfig = signingConfigs["shared"]
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("screenshots.dir", screenshots.path)
                // Robolectric downloads Android itself: use the mirror settings.gradle.kts uses.
                it.systemProperty(
                    "robolectric.dependency.repo.url",
                    "https://maven-central.storage-download.googleapis.com/maven2",
                )
            }
        }
    }
}

/** Writes the titles of the pull requests that changed the app, newest first, into the app. */
abstract class ListChanges : DefaultTask() {
    @get:Input
    abstract val titles: Property<String>

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @TaskAction
    fun write() =
        assets
            .file("changes.txt")
            .get()
            .asFile
            .writeText(titles.get())
}

val listChanges =
    tasks.register<ListChanges>("listChanges") {
        titles =
            providers
                .exec {
                    workingDir = rootDir
                    commandLine("git", "log", "--no-merges", "--format=%s", "--", "app/src/main")
                }.standardOutput.asText
    }

androidComponents {
    onVariants { it.sources.assets?.addGeneratedSourceDirectory(listChanges, ListChanges::assets) }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
