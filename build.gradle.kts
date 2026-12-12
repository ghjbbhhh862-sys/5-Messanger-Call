plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.controller.multimessenger"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.controller.multimessenger"
        minSdk = 28
        targetSdk = 34
        versionCode = 2
        versionName = "1.1.0-fast"
