plugins {
    id("com.android.application") version "8.5.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.24" apply false
    // phone notifications: reads app/google-services.json (only when that file is there)
    id("com.google.gms.google-services") version "4.4.2" apply false
}
