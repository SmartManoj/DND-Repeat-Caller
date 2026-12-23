plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// The upload key for Google Play comes from the environment, so that no secret is in the project:
// KS (the keystore file), KS_ALIAS and KS_PASS. KS_KEY_PASS is necessary only if the key has its
// own password.
val uploadKeystore: String? = System.getenv("KS")

android {
    namespace = "com.smartmanoj.dnd"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.smartmanoj.dnd"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        if (uploadKeystore != null) {
            create("upload") {
                storeFile = file(uploadKeystore)
                storePassword = System.getenv("KS_PASS")
                keyAlias = System.getenv("KS_ALIAS")
                keyPassword = System.getenv("KS_KEY_PASS") ?: System.getenv("KS_PASS")
            }
        }
    }

    // The two variants differ only in how they get the caller's number.
    flavorDimensions += "channel"
    productFlavors {
        // Reads the number from the call-state broadcast, which needs the Call logs permission.
        // For installation by hand: Google Play does not allow that permission for this app.
        create("full") {
            dimension = "channel"
            buildConfigField("boolean", "SCREENING_ROLE", "false")
            // Same key as debug builds, so a release build can replace a debug build on the phone.
            signingConfig = signingConfigs.getByName("debug")
        }
        // Gets the number as the phone's "Caller ID & spam app" (the call screening role).
        // For Google Play: no Call logs permission.
        create("play") {
            dimension = "channel"
            buildConfigField("boolean", "SCREENING_ROLE", "true")
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
        }
    }

    buildTypes {
        release {
            // Small and quick to start: Android starts the app from zero for most calls.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // No signing key here: each variant sets its own key.
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
