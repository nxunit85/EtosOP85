plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi")
}

android {
    namespace = "com.worktools.emptylog"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.worktools.emptylog"
        minSdk = 24          // Android 7.0
        targetSdk = 34
        // Each GitHub build gets a higher number, so Android sees it as a newer version.
        val build = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionCode = build
        versionName = "0.1.$build"
    }

    // One fixed key for every build, wherever it's built. Android only installs an update
    // over the old version if both are signed with the same key, so this keeps your logs.
    signingConfigs {
        create("shared") {
            storeFile = file("emptylog.keystore")
            storePassword = "emptylog"
            keyAlias = "emptylog"
            keyPassword = "emptylog"
        }
    }

    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("shared")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("shared")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("com.google.zxing:core:3.5.3")   // QR code encoding (pure Java, offline)
    implementation("com.journeyapps:zxing-android-embedded:4.3.0") // camera scanner for location labels
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}
