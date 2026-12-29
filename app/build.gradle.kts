
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.scalelauncher.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.scalelauncher.app"
        minSdk = 29
        targetSdk = 35

        // Official signature verification
        buildConfigField(
            "boolean",
            "OFFICIAL_CHECK",
            (!System.getenv("KEYSTORE_FILE").isNullOrEmpty()).toString()
        )

        versionCode = 20
        versionName = "2.4.0"
    }

    signingConfigs {
        getByName("debug") {
            val own = System.getenv("KEYSTORE_FILE")

            if (own.isNullOrEmpty()) {
                storeFile = file("debug.keystore")
            } else {
                storeFile = file(own)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = "scalelauncher"
                keyPassword = System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    lint {
        checkReleaseBuilds = false
    }

    buildFeatures {
        aidl = true
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // Existing Shizuku integration
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    // TLS 1.3 / Wireless Debugging
    implementation("org.conscrypt:conscrypt-android:2.5.3")

    // Jetpack Compose BOM
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))

    // Compose UI
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    // Android Activity Compose
    implementation("androidx.activity:activity-compose:1.10.0")

    // Coil image loading
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Android Lifecycle
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-savedstate:2.8.7")

    // Saved State
    implementation("androidx.savedstate:savedstate-ktx:1.2.1")

    // Testing
    testImplementation("junit:junit:4.13.2")
}
