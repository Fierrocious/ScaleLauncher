
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.scalelauncher.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.scalelauncher.app"
        minSdk = 29
        targetSdk = 35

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

    composeOptions {
        // Use a Compose compiler version compatible with your Kotlin version.
        kotlinCompilerExtensionVersion = "1.5.15"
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

    // TLS 1.3 support for Wireless Debugging pairing
    implementation("org.conscrypt:conscrypt-android:2.5.3")

    // Jetpack Compose
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")

    // Coil image loading for Compose
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Lifecycle and overlay ownership
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel:2.9.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-savedstate:2.9.1")

    // Saved State
    implementation("androidx.savedstate:savedstate-ktx:1.3.0")

    // Testing
    testImplementation("junit:junit:4.13.2")
}
