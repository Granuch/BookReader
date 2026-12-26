import java.util.Properties

// Kotlin support is built into the Android Gradle Plugin since 9.0,
// so only the Compose compiler plugin is applied separately.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.room)
}

fun properties(path: Any): Properties? =
    providers.fileContents(layout.file(provider { file(path) })).asText.orNull?.let { text -> Properties().apply { load(text.reader()) } }

// `keystore.properties` is not in Git and only says where the file with the secrets is. Without it,
// as in CI, the release build is left unsigned.
val signing: Properties? = properties(rootProject.file("keystore.properties"))?.let { pointer ->
    val path = checkNotNull(pointer.getProperty("signing")) { "keystore.properties has no line \"signing=...\"" }
    checkNotNull(properties(path)) { "The file with the signing secrets is missing: $path" }
}

/**
 * Android installs only what has a larger code, so a beta gets its own number and the release after
 * it the last one, 99: 0.1.0-beta.1 is 10001 and 0.1.0 is 10099.
 */
fun codeOf(version: String): Int {
    val (major, minor, patch, beta) = checkNotNull(Regex("""(\d+)\.(\d{1,2})\.(\d{1,2})(?:-beta\.([1-9]\d?))?""").matchEntire(version)) {
        "version.properties: \"$version\" is not like 1.2.3 or 1.2.3-beta.4"
    }.destructured
    check(beta != "99") { "A beta cannot have the number 99" }
    return major.toInt() * 1_000_000 + minor.toInt() * 10_000 + patch.toInt() * 100 + (beta.toIntOrNull() ?: 99)
}

val appVersion: String = checkNotNull(properties(rootProject.file("version.properties"))?.getProperty("version")) { "version.properties has no version" }

android {
    namespace = "io.github.granuch.tomesmith"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "io.github.granuch.tomesmith"
        minSdk = 33
        targetSdk = 37
        versionCode = codeOf(appVersion)
        versionName = appVersion
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        signing?.let { secrets ->
            create("release") {
                storeFile = file(secrets.getProperty("storeFile"))
                storePassword = secrets.getProperty("storePassword")
                keyAlias = secrets.getProperty("keyAlias")
                keyPassword = secrets.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
        }
        debug {
            // The test build lives next to the working app and never touches its data.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    // The migration tests build old databases from the schemas.
    sourceSets.getByName("androidTest").assets.directories.add("schemas")

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

/** The app reads in it what is new after an update, without the internet. */
abstract class CopyChangelog : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val changelog: RegularFileProperty

    @get:OutputDirectory
    abstract val folder: DirectoryProperty

    @TaskAction
    fun copy() {
        changelog.get().asFile.copyTo(folder.get().file("CHANGELOG.md").asFile, overwrite = true)
    }
}

androidComponents {
    onVariants { variant ->
        val copy = tasks.register<CopyChangelog>("copy${variant.name.replaceFirstChar(Char::uppercase)}Changelog") {
            changelog = rootProject.layout.projectDirectory.file("CHANGELOG.md")
        }
        variant.sources.assets?.addGeneratedSourceDirectory(copy, CopyChangelog::folder)
    }
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.sqlite.bundled)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.coil.compose)
    implementation(libs.jsoup)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kxml2)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
