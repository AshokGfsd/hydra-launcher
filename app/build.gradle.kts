plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val hydraSigningFile = System.getenv("HYDRA_SIGNING_FILE")
val hydraSigningPassword = System.getenv("HYDRA_SIGNING_PASSWORD")
require(System.getenv("GITHUB_ACTIONS") != "true" || (!hydraSigningFile.isNullOrBlank() && !hydraSigningPassword.isNullOrBlank())) {
    "CI requires the permanent HYDRA signing key."
}
require(hydraSigningFile.isNullOrBlank() == hydraSigningPassword.isNullOrBlank()) {
    "Configure both signing environment variables."
}

android {
    signingConfigs {
        if (!hydraSigningFile.isNullOrBlank() && !hydraSigningPassword.isNullOrBlank()) {
            getByName("debug") {
                storeFile = file(hydraSigningFile)
                storeType = "PKCS12"
                storePassword = hydraSigningPassword
                keyAlias = "hydra-launcher"
                keyPassword = hydraSigningPassword
            }
        }
    }
    namespace = "com.aura.launcher"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.aura.launcher"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "2.1-performance"
    }

    buildTypes {
        release {
            // Signed with the debug key so `assembleRelease` gives an APK you can install straight away.
            // Create your own keystore before publishing anywhere.
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

// No third-party dependencies: the app uses only the Android framework (WebView + PackageManager).
