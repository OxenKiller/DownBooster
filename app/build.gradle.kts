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
        versionCode = 34
        versionName = "4.8"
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
            vcsInfo.include = false // Nothing about the computer it was built on.
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    // Don't embed Google's encrypted dependency blob in the APK.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    buildFeatures { aidl = true }

    packaging {
        // Only for tools that inspect Kotlin code; the app never reads them.
        resources.excludes += listOf("kotlin/**", "META-INF/*.version", "META-INF/com/android/build/gradle/**")
        dex.useLegacyPackaging = true // Compressed, for a smaller download.
    }

    lint { warningsAsErrors = false; abortOnError = true }
}

// Only the Android framework, plus the MIT-licensed Shizuku client for users who have Shizuku.
// Only labels for programmers, which Shizuku's library asks for. The app works without, so it has no Google library at all.
configurations.matching { it.name.endsWith("RuntimeClasspath") }.configureEach { exclude("androidx.annotation") }

dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
