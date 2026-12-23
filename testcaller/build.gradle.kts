// Test tool only. It places fake incoming calls on the phone, so the main app can be tested
// without a second phone. Do not keep it installed.
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.smartmanoj.dnd.testcaller"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.smartmanoj.dnd.testcaller"
        minSdk = 35
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
