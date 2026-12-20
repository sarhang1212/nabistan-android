plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
// phone notifications need app/google-services.json (from the Firebase console); without it the app builds and works, just without them
if (file("google-services.json").exists()) apply(plugin = "com.google.gms.google-services")

android {
    namespace = "app.nabistan.bubble"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.nabistan.bubble"
        minSdk = 29
        targetSdk = 34
        versionCode = 186
        versionName = "10.93"
    }

    // one fixed key, so each new build installs as an update over the old one
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
            // sign every way (old + new): some phone installers only accept the old (v1) signature
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    androidResources {
        // keep the avatar's motion files uncompressed-friendly and include every asset
        ignoreAssetsPattern = "!.svn:!.git:!.ds_store:!*.scc:!CVS:!thumbs.db:!picasa.ini:!*~"
        // the sound model is read straight from the app, so it must not be compressed
        noCompress += listOf("tflite")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.webkit:webkit:1.11.0")
    implementation("org.tensorflow:tensorflow-lite-task-audio:0.4.4")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
    // signing in with Google (the phone's own account chooser)
    implementation("androidx.credentials:credentials:1.2.2")
    implementation("androidx.credentials:credentials-play-services-auth:1.2.2")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    // phone notifications (Firebase Cloud Messaging)
    implementation(platform("com.google.firebase:firebase-bom:32.8.1"))
    implementation("com.google.firebase:firebase-messaging")
}
