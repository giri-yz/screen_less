plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.hk.focusguard"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.hk.focusguard"
        minSdk = 26
        targetSdk = 34
        versionCode = 5
        versionName = "1.4"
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
    buildFeatures { compose = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
}
