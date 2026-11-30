import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val victron = Properties().apply {
    val f = rootProject.file("victron.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "za.lc79.dash"
    compileSdk = 34

    defaultConfig {
        applicationId = "za.lc79.dash"
        // Head units often run old Android; keep this low.
        minSdk = 24
        // 28 on purpose: Android 10+ only lets apps targeting <= 28 add/enable Wi-Fi networks directly, and treats their
        // location access as always-on (needed for BLE/Wi-Fi scans while the screen is not showing). This is a sideloaded app.
        targetSdk = 28
        versionCode = 1
        versionName = "0.2"
        buildConfigField("String", "VICTRON_MAC", "\"${victron.getProperty("mac", "")}\"")
        buildConfigField("String", "VICTRON_KEY", "\"${victron.getProperty("key", "")}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")   // personal sideload: debug-signed is fine
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation(platform("androidx.compose:compose-bom:2024.09.02"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
