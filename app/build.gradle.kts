plugins {
    id("com.android.application") version "8.13.0"
    id("org.jetbrains.kotlin.android") version "2.2.20"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20"
    id("org.jetbrains.kotlin.plugin.serialization") version "2.2.20"
    id("io.github.takahirom.roborazzi") version "1.52.0"
}

android {
    namespace = "com.emilioeh.semachorus"
    compileSdk = 36

    defaultConfig {
        // ".preview" so the real app can sit next to this one later.
        applicationId = "com.emilioeh.semachorus.preview"
        minSdk = 33
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1.$versionCode"
        // The emulator is a computer, so its test build gets the engine for that. The Fold never needs it.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += if (providers.gradleProperty("emulator").isPresent) "x86_64" else "arm64-v8a" }
        externalNativeBuild { cmake { arguments += "-DANDROID_STL=c++_static" } }
    }
    buildTypes {
        // GitHub never has the permanent key. The Fold's build leaves it unsigned and gets signed in private.
        // The emulator's build is only for tests, so any key will do.
        release { signingConfig = if (providers.gradleProperty("emulator").isPresent) signingConfigs.getByName("debug") else null }
    }
    lint.checkReleaseBuilds = false
    buildFeatures { compose = true; buildConfig = true; aidl = true }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    // The engine looks for its parts by file name, so they are unpacked when you install the app.
    // The AI chip opens its half by file path too, and it isn't an Android library, so nothing may be taken out of it.
    packaging.jniLibs { useLegacyPackaging = true; keepDebugSymbols += "**/libggml-htp-*.so" }
    sourceSets["main"].res.srcDir("../assets/icon/android/res") // the icon Emilio chose, kept in one place
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions.unitTests {
        isIncludeAndroidResources = true
        all {
            it.maxHeapSize = "3g"
            // For TalkCheck, which talks to the real model. See the "talk" job.
            System.getenv("TALK")?.let { lib -> it.systemProperty("java.library.path", lib) }
        }
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    testImplementation("org.robolectric:robolectric:4.16")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.52.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.52.0")
    testImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}
