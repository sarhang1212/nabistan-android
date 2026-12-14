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
        versionCode = 11
        versionName = "2.0"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("../debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
            // sign every way (old + new): some phone installers only accept the old (v1) signature
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    androidResources { noCompress += listOf("tflite") }
    sourceSets["main"].assets.srcDir(rootProject.file("wear/build/nabassets"))
}

// lives inside the app folder (so one upload carries phone + watch), but builds into <root>/wear/build
layout.buildDirectory.set(rootProject.layout.projectDirectory.dir("wear/build"))

// the watch uses the phone app's sound model (fetched by the build into the app's assets)
val copyModel by tasks.registering(Copy::class) {
    from(file("../src/main/assets/web/mp")) { include("yamnet.tflite") }
    into(rootProject.file("wear/build/nabassets"))
}
tasks.named("preBuild") { dependsOn(copyModel) }

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("org.tensorflow:tensorflow-lite-task-audio:0.4.4")
    implementation("com.google.android.gms:play-services-wearable:18.2.0")
}
