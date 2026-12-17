// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    // === V2Plus: Google services (Firebase) plugin ===
    id("com.google.gms.google-services") version "4.4.2" apply false
}

buildscript {
    dependencies {
        classpath(libs.gradle.license.plugin)
        // Keep built-in Kotlin aligned with the Compose compiler.
        classpath(libs.kotlin.gradle.plugin)
    }
}
