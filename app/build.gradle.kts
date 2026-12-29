plugins {
    id("com.android.application")
}

android {
    namespace = "com.nova.vpn"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.nova.vpn"
        minSdk = 24
        targetSdk = 35
        versionCode = 15
        versionName = "0.3.3"
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    implementation("com.github.singbox-libbox:libbox-android:1.13.12")
}
