plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Goes up with every release. Android compares the number made from it.
val version = "0.3.0"

android {
    namespace = "io.github.loque036.mirilla"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "io.github.loque036.mirilla"
        minSdk = 29
        targetSdk = 36
        versionCode = version.split(".").map { it.toInt() }.let { (a, b, c) -> a * 10_000 + b * 100 + c }
        versionName = version
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // Only the release workflow has the key.
    val key = System.getenv("SIGNING_FILE")
    if (key != null) signingConfigs.create("release") {
        storeFile = file(key)
        storeType = "pkcs12"
        storePassword = System.getenv("SIGNING_PASSWORD")
        keyAlias = "mirilla"
        keyPassword = System.getenv("SIGNING_PASSWORD")
    }
    // Not a secret: test builds only need to have the same key every time.
    signingConfigs.getByName("debug") {
        storeFile = file("test.key")
        storeType = "pkcs12"
        storePassword = "android"
        keyAlias = "test"
        keyPassword = "android"
    }
    buildTypes {
        // Installs next to the real app.
        debug { applicationIdSuffix = ".debug" }
        release {
            // Not made smaller, so that it is the same code that the device tests try.
            isMinifyEnabled = false
            if (key != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures.compose = true
    buildFeatures.buildConfig = true
    lint {
        warningsAsErrors = false
        // Watching for the doorbell needs a service of its own kind; see the README.
        disable += "BatteryLife"
        // Allowed for the whole app under compilerOptions, which lint does not see.
        disable += "UnsafeOptInUsageError"
    }
}

kotlin {
    compilerOptions {
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
            "androidx.media3.common.util.UnstableApi",
        )
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.media3:media3-exoplayer:1.11.2")
    implementation("androidx.media3:media3-datasource-okhttp:1.11.2")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
