import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val localProps = Properties().apply {
    rootProject.file("local.properties").takeIf { it.isFile }?.inputStream()?.use { load(it) }
}
val keystorePath = providers.gradleProperty("pocket.keystore.file").orNull
    ?: localProps.getProperty("pocket.keystore.file")
val keystorePassword = providers.gradleProperty("pocket.keystore.password").orNull
    ?: localProps.getProperty("pocket.keystore.password")
val keystoreAlias = providers.gradleProperty("pocket.keystore.alias").orNull
    ?: localProps.getProperty("pocket.keystore.alias") ?: "pocket"
val hasPinnedKeystore = !keystorePath.isNullOrBlank() && !keystorePassword.isNullOrBlank()

android {
    if (hasPinnedKeystore) {
        signingConfigs.create("pocket") {
            storeFile = file(keystorePath!!)
            storePassword = keystorePassword!!
            keyAlias = keystoreAlias
            keyPassword = keystorePassword!!
        }
    }

    namespace = "dev.pocketpi"
    compileSdk {
        // Compose 1.13.1 (BOM 2026.12.00) requires API 37.1+; platform 37.2 is installed here.
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "dev.pocketpi"
        minSdk = 30
        targetSdk = 36
        versionCode = 1901
        versionName = "1.0.1"
        ndk { abiFilters += "arm64-v8a" }
    }

    buildTypes {
        debug {
            // Installs beside any other Pi app.
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            if (hasPinnedKeystore) signingConfig = signingConfigs.getByName("pocket")
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (hasPinnedKeystore)
                signingConfigs.getByName("pocket") else signingConfigs.getByName("debug")
        }
    }

    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { jniLibs { useLegacyPackaging = true } }
    kotlin { jvmToolchain(21) }

    // AppCompat's emoji2-views-helper resolves at its own requested version (1.7.0), which keeps
    // offline builds reproducible without forcing a downgrade.
}

// A release without the pinned keystore would be signed with the public debug key. Fail fast when a
// release task is actually requested, without breaking `assembleDebug` for contributors who have no keystore.
tasks.matching { it.name.contains("Release") }.configureEach {
    doFirst {
        if (!hasPinnedKeystore) {
            error("Release signing keystore not configured: set pocket.keystore.file/password in local.properties or Gradle properties")
        }
    }
}

dependencies {
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    // ui-tooling-preview is omitted: nothing imports @Preview, and it pins a BOM version that is
    // not available for offline builds.
    implementation(libs.compose.material3)
    // LoadingIndicator/ContainedLoadingIndicator morph between RoundedPolygons, so the Expressive
    // loading mark needs this even though nothing else in the app draws a shape from it.
    implementation(libs.androidx.graphics.shapes)
    implementation(libs.material.icons.extended)
    // Android 12+ always owns the launch window; core-splashscreen is the supported way to control
    // it. Material 1.14 supplies the Theme.Material3 parents and the windowSplashScreen*
    // attributes the compat path reads on API < 31.
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.google.material)
    implementation(libs.nativeloader.engine)
}
