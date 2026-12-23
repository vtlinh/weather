plugins {
    id("com.android.application")
}

// Every CI run counts up, so a newer build always installs over an older one.
val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toInt() ?: 1

val screenshots = file("build/screenshots")

android {
    namespace = "dev.vtlinh.weather"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.vtlinh.weather"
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
            all { it.systemProperty("screenshots.dir", screenshots.path) }
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
}
