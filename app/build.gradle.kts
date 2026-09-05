plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.videoshare.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.videoshare.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 12
        versionName = "1.2"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
}

kotlin {
    jvmToolchain(17)
}
