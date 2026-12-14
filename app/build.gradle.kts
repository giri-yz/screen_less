plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.hk.focusguard"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.hk.focusguard"
        minSdk = 26
        targetSdk = 34
        versionCode = 2
        versionName = "1.1"
    }

    // Fixed signing key (from GitHub secrets) so updates install over the old version.
    // Without the secrets the normal debug key is used.
    val ksFile = file("focusguard.keystore")
    val ksPass = System.getenv("KEYSTORE_PASSWORD")
    if (ksFile.exists() && !ksPass.isNullOrEmpty()) {
        signingConfigs {
            create("fixed") {
                storeFile = ksFile
                storePassword = ksPass
                keyAlias = "focusguard"
                keyPassword = ksPass
            }
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfigs.findByName("fixed")?.let { signingConfig = it }
        }
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
