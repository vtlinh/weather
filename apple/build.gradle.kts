import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

plugins {
    kotlin("multiplatform") version "2.5.0"
}

repositories {
    maven("https://maven-central.storage-download.googleapis.com/maven2")
    mavenCentral()
}

/** The Android app's own, which the Mac app reads as they are. */
val androidResources = file("../app/src/main/res")

/** Writes the numbers that code knows resources by, as Android's build does for the Android app. */
abstract class WriteResourceNumbers : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val resources: DirectoryProperty

    @get:OutputDirectory
    abstract val code: DirectoryProperty

    @TaskAction
    fun write() {
        val names = sortedMapOf<String, MutableSet<String>>()

        fun add(
            type: String,
            name: String,
        ) = names.getOrPut(type) { sortedSetOf() }.add(name)
        val folders =
            resources
                .get()
                .asFile
                .listFiles()
                .orEmpty()
        for (file in folders.flatMap { it.listFiles().orEmpty().toList() }) {
            val type = file.parentFile.name.substringBefore("-")
            if (type != "values") add(type, file.name.substringBefore("."))
            if (type != "values" && type != "layout") continue
            val root =
                DocumentBuilderFactory
                    .newInstance()
                    .newDocumentBuilder()
                    .parse(file)
                    .documentElement
            val all = root.getElementsByTagName("*")
            val elements = listOf(root) + List(all.length) { all.item(it) as Element }
            if (type == "layout") {
                // Any attribute can be the first to name one.
                for (element in elements) {
                    val attributes = element.attributes
                    List(attributes.length) { attributes.item(it).nodeValue }
                        .filter { it.startsWith("@+id/") }
                        .forEach { add("id", it.removePrefix("@+id/")) }
                }
            } else {
                elements.filter { it.parentNode == root }.forEach {
                    add(it.tagName.replace("string-array", "array"), it.getAttribute("name").replace('.', '_'))
                }
            }
        }
        val text =
            buildString {
                appendLine("package vu.linh.weather\n\nobject R {")
                var number = 1
                val inOrder = mutableListOf<String>()
                for ((type, ofType) in names) {
                    appendLine("    object $type {")
                    for (name in ofType) {
                        appendLine("        const val $name = ${number++}")
                        inOrder += "$type/$name"
                    }
                    appendLine("    }")
                }
                appendLine("}\n\n/** Of the resource with each number, from 1 on. */")
                appendLine("internal val RESOURCE_NAMES = \"\"\"${inOrder.joinToString(" ")}\"\"\".split(\" \")")
            }
        code
            .file("R.kt")
            .get()
            .asFile
            .writeText(text)
    }
}

val writeResourceNumbers =
    tasks.register<WriteResourceNumbers>("writeResourceNumbers") {
        resources = androidResources
        code = layout.buildDirectory.dir("generated/resources")
    }

kotlin {
    macosArm64 {
        binaries.framework {
            baseName = "Shared"
            isStatic = true
        }
    }
    // Only to know that the shared code stays ready for an iPhone.
    iosArm64()

    applyDefaultHierarchyTemplate()
    sourceSets {
        appleMain {
            kotlin.srcDir("../shared/src")
            kotlin.srcDir(writeResourceNumbers)
            dependencies {
                implementation("org.jetbrains.kotlinx:kotlinx-datetime:0.9.1")
                implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
            }
        }
        appleTest.dependencies { implementation(kotlin("test")) }
        all {
            languageSettings.optIn("kotlinx.cinterop.ExperimentalForeignApi")
            languageSettings.optIn("kotlinx.cinterop.BetaInteropApi")
            languageSettings.optIn("kotlin.time.ExperimentalTime")
        }
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.targets.native.tasks.KotlinNativeTest>().configureEach {
    testLogging { exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    environment("RESOURCES", androidResources.path)
    environment("SAMPLES", file("../app/src/test/resources").path)
    environment(
        "PICTURES",
        layout.buildDirectory
            .dir("pictures")
            .get()
            .asFile.path,
    )
}
