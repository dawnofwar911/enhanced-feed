import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// An optional keystore.properties (gitignored) signs local release builds. CI doesn't write one: it
// builds with the debug key and re-signs the APK with the release key (v3 only, signing/README.md).
// Builds without it fall back to the debug key.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "dev.dawnofwar911.enhancedfeed"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "dev.dawnofwar911.enhancedfeed"
        minSdk = 31
        targetSdk = 37
        // Build number: CI run number plus BUILD_NUMBER_OFFSET (build.yml: the repo was recreated, run numbers
        // restarted), or BUILD_NUMBER, which release.yml sets for a stable release.
        versionCode = System.getenv("BUILD_NUMBER")?.toIntOrNull()
            ?: ((System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt() + (System.getenv("BUILD_NUMBER_OFFSET") ?: "0").toInt())
        // A stable release (release.yml, built on its v1.2.3 tag) is exactly "1.2.3" (RELEASE_VERSION);
        // nightly, pull request and local builds are "<appVersion>-<short sha>", where appVersion
        // (gradle.properties) is the latest stable release, e.g. "1.1.1-2b9a32a". The in-app updater
        // reads the sha after the last "-", so the prefix can change freely.
        val appVersion = (project.findProperty("appVersion") as String?)?.takeIf { it.isNotBlank() } ?: "1.0.0"
        versionName = System.getenv("RELEASE_VERSION")?.takeIf { it.isNotBlank() }
            ?: ("$appVersion-" + (System.getenv("GITHUB_SHA")?.take(7) ?: "local"))
        // 64-bit ARM only: ML Kit Translate (story Translate) ships a ~16 MB native library per ABI,
        // stored uncompressed, so all four ABIs would add ~60 MB to the APK. Every Android 12+
        // (minSdk 31) phone this targets is arm64; emulators need an arm64 image.
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        create("ci") {
            if (keystoreProps.isNotEmpty()) {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (keystoreProps.isNotEmpty()) signingConfigs.getByName("ci") else signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    lint {
        checkReleaseBuilds = false
        // CI runs lintDebug and keeps the HTML/XML report as an artifact; findings don't fail the build.
        abortOnError = false
        // Translations (values-<lang>/) can trail a new English string; lint lists it, the build goes on.
        warning += "MissingTranslation"
    }

    testOptions {
        // JVM unit tests cover pure logic; any Android stub they touch returns a default instead of throwing.
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(project(":core-protocol"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.coil.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.viewmodel)
    implementation(libs.androidx.savedstate)
    implementation(libs.blur.engine.view)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.mlkit.translate)
    implementation(libs.mlkit.language.id)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.serialization.json)
    testImplementation(libs.org.json)
}
