plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.emilioeh.semachorus.speedtest"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.emilioeh.semachorus.test" // not the first app's name, so both can be installed
        minSdk = 33
        targetSdk = 36
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1.$versionCode"
        // -Pspark: the small app that only tests Spark. Another name, so it installs beside Sema Test.
        val spark = providers.gradleProperty("spark").isPresent
        if (spark) applicationId = "com.emilioeh.semachorus.spark"
        manifestPlaceholders["screen"] = if (spark) ".SparkActivity" else ".MainActivity"
        manifestPlaceholders["label"] = if (spark) "Sema Spark Test" else "@string/app_name"
        ndk {
            abiFilters += "arm64-v8a"
            if (providers.gradleProperty("emulator").isPresent) abiFilters += "x86_64" // only to test the screens
        }
        // The emulator build gets its "model" from a slow little server on the build machine. See try-on-emulator.sh.
        val emulator = providers.gradleProperty("emulator").isPresent
        buildConfigField("boolean", "EMULATOR", "$emulator")
        manifestPlaceholders["plainHttp"] = "$emulator"
        manifestPlaceholders["netSec"] = if (emulator) "@xml/network_security_config_emulator" else "@xml/network_security_config"
        buildConfigField("String", "ENGINE", "\"${System.getenv("LLAMA") ?: "local"}\"")
    }
    buildFeatures { buildConfig = true }
    if (providers.gradleProperty("spark").isPresent) sourceSets["main"].assets.srcDir("../spark")
    sourceSets["main"].assets.srcDir("../answers") // the questions, if there is no newer list online
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // The engine files must be unpacked at install: the AI chip opens its part by file path.
    packaging.jniLibs {
        useLegacyPackaging = true
        keepDebugSymbols += "**/*.so"
    }
    testOptions.unitTests.isReturnDefaultValues = true
}

kotlin { jvmToolchain(17) }

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517") // Android's own copy is empty in unit tests
}
