import groovy.json.JsonOutput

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

/**
 * Writes what each version brought, newest first, into the app as `releases.json`. A file added to release-notes/ belongs
 * to the first version that had it, which git knows because CI tags what it publishes.
 */
abstract class ListReleases : DefaultTask() {
    @get:Input
    abstract val version: Property<String>

    @get:Input
    abstract val gitLog: Property<String>

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val notes: DirectoryProperty

    @get:OutputDirectory
    abstract val assets: DirectoryProperty

    @TaskAction
    fun write() {
        val releases = linkedMapOf(version.get() to mutableListOf<String>())
        var notesOfVersion = releases.getValue(version.get())
        for (line in gitLog.get().lines()) {
            TAG.find(line)?.let { notesOfVersion = releases.getOrPut(it.groupValues[1]) { mutableListOf() } }
            // The text comes from the file as it is now, so that it can still be corrected.
            ADDED_NOTES.find(line)?.let {
                val file = notes.file(it.groupValues[1]).get().asFile
                if (file.exists()) notesOfVersion += file.readLines().filter(String::isNotBlank)
            }
        }
        releases.values.filter { it.isEmpty() }.forEach { it += "Minor bug fixes" }
        // From before CI tagged them.
        for (line in notes
            .file("before-tags.tsv")
            .get()
            .asFile
            .readLines()) {
            val (oldVersion, note) = line.split('\t')
            releases.getOrPut(oldVersion) { mutableListOf() } += note
        }
        val json = JsonOutput.toJson(releases.map { (version, notes) -> mapOf("version" to version, "notes" to notes) })
        assets
            .file("releases.json")
            .get()
            .asFile
            .writeText(json)
    }

    private companion object {
        val TAG = Regex("""^tag: (1\.\d+)""")
        val ADDED_NOTES = Regex("""^A\trelease-notes/(.+\.txt)$""")
    }
}

val listReleases =
    tasks.register<ListReleases>("listReleases") {
        version = "1.$buildNumber"
        notes = rootProject.layout.projectDirectory.dir("release-notes")
        gitLog =
            providers
                .exec {
                    workingDir = rootDir
                    commandLine(
                        "git",
                        "log",
                        "--first-parent",
                        "--diff-merges=first-parent",
                        "--no-renames",
                        "--name-status",
                        "--decorate-refs=refs/tags/1.*",
                        "--format=%D",
                    )
                }.standardOutput.asText
    }

androidComponents {
    onVariants { it.sources.assets?.addGeneratedSourceDirectory(listReleases, ListReleases::assets) }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
