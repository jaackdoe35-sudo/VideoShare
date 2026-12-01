plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.videoshare.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.videoshare.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 22
        versionName = "2.2"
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

dependencies {
    implementation("androidx.media3:media3-exoplayer:1.10.0")
    implementation("androidx.media3:media3-ui:1.10.0")
    implementation("androidx.media3:media3-session:1.10.0")
    testImplementation("junit:junit:4.13.2")
}
