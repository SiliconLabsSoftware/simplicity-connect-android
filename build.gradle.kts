// Top-level build file where you can add configuration options common to all sub-projects/modules.

plugins {
    id("com.android.application") version "9.4.1" apply false
    id("org.jetbrains.kotlin.android") version "2.2.10" apply false
    id("org.jetbrains.kotlin.plugin.parcelize") version "2.2.10" apply false
    id("org.jetbrains.kotlin.kapt") version "2.2.10" apply false
    id("com.google.dagger.hilt.android") version "2.57.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.10" apply false
    id("dev.detekt") version "2.0.0-alpha.6" apply false
}

buildscript {
    repositories {
        mavenCentral()
        google()
        gradlePluginPortal()
        maven { url = uri("https://jitpack.io") }
        maven {
            url = uri("https://maven.google.com/")
            name = "Google"
        }
    }
}

allprojects {
    // Previously: buildDir = File("Builds/${rootProject.name}/${project.name}")
    // Removed because the nested "Builds/bluegecko_android_app/mobile/..." path added ~42 chars
    // to every build output, pushing KSP/Hilt-generated Java source paths over Windows' 260-char
    // MAX_PATH limit and breaking compileSi-ConnectReleaseJavaWithJavac with "error reading ..."
    // for every Hilt annotation-processor output. Defaulting to `build/` keeps paths short.
    repositories {
        mavenCentral()
        google()
        gradlePluginPortal()
    }
}
