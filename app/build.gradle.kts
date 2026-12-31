import org.gradle.process.ExecOperations
import javax.inject.Inject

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

    // What the Mac app runs too. See shared/README.md.
    sourceSets["main"].kotlin.directories += "../shared/src"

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
                // Drawing takes several gigabytes of memory in each.
                it.maxParallelForks = 2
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

/** Writes what each version brought into the app as `releases.json`. */
abstract class ListReleases
    @Inject
    constructor(
        private val processes: ExecOperations,
    ) : DefaultTask() {
        @get:Input
        abstract val command: ListProperty<String>

        @get:OutputDirectory
        abstract val assets: DirectoryProperty

        @TaskAction
        fun write() {
            assets.file("releases.json").get().asFile.outputStream().use { file ->
                processes.exec {
                    commandLine(command.get())
                    standardOutput = file
                }
            }
        }
    }

val listReleases =
    tasks.register<ListReleases>("listReleases") {
        command = listOf("python3", rootProject.file("scripts/list-releases.py").path, "android", "1.$buildNumber")
        // It reads the repository's history, which Gradle doesn't watch.
        outputs.upToDateWhen { false }
    }

androidComponents {
    onVariants { it.sources.assets?.addGeneratedSourceDirectory(listReleases, ListReleases::assets) }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
