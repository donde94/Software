plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "fi.poiminnat"
    compileSdk = 34
    defaultConfig {
        applicationId = "fi.poiminnat"
        minSdk = 24
        targetSdk = 34
        versionCode = 16
        versionName = "1.0"
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            // signed by hand on the developer's own computer, the key is never in this repository
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.1")
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
}
