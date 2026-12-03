plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
val hydraSigningFile = System.getenv("HYDRA_SIGNING_FILE")
val hydraSigningPassword = System.getenv("HYDRA_SIGNING_PASSWORD")
val hydraCi = System.getenv("GITHUB_ACTIONS") == "true"
require(!hydraCi || (!hydraSigningFile.isNullOrBlank() && !hydraSigningPassword.isNullOrBlank())) {
    "CI requires the permanent HYDRA signing key; refusing to generate a temporary debug signature."
}
require((hydraSigningFile.isNullOrBlank()) == (hydraSigningPassword.isNullOrBlank())) {
    "Both HYDRA signing environment variables must be configured together."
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
    namespace = "com.hydra.launcher"
    compileSdk = 35
    defaultConfig { applicationId = "com.hydra.launcher"; minSdk = 26; targetSdk = 35; versionCode = 9; versionName = "0.6.0-aura" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
