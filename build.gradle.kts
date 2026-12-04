plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Nabistan for Wear OS: the watch listens by itself and vibrates for important sounds around you.
android {
    namespace = "app.nabistan.wear"
    compileSdk = 34

    defaultConfig {
        // same id as the phone app: Google only lets the watch and phone apps talk when the ids match
        applicationId = "app.nabistan.bubble"
        minSdk = 30
        targetSdk = 34
        versionCode = 2
        versionName = "1.1"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("../app/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    androidResources { noCompress += listOf("tflite") }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.tensorflow:tensorflow-lite-task-audio:0.4.4")
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
}
