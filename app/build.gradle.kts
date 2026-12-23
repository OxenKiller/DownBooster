import java.util.Properties

plugins {
    id("com.android.application")
}

// Optional: release builds are signed when keystore.properties exists (never committed).
val signing = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "app.openbooster"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.openbooster"
        minSdk = 28
        targetSdk = 37
        versionCode = 7
        versionName = "3.1"
    }

    signingConfigs {
        if (signing.containsKey("storeFile")) create("release") {
            storeFile = file(signing.getProperty("storeFile"))
            storePassword = signing.getProperty("storePassword")
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // Don't embed Google's encrypted dependency blob in the APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint { warningsAsErrors = false; abortOnError = true }
}

// Deliberately no dependencies: only the Android framework.
