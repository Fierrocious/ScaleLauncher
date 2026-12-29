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
        // The signature check is only switched on for builds signed with the release key.
        buildConfigField("boolean", "OFFICIAL_CHECK", (!System.getenv("KEYSTORE_FILE").isNullOrEmpty()).toString())
        versionCode = 20
        versionName = "2.4.0"
    }
    signingConfigs {
        getByName("debug") {
            // Uses your private release key when the cloud build provides one.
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
        getByName("release") { signingConfig = signingConfigs.getByName("debug") }
    }
    lint { checkReleaseBuilds = false }
    buildFeatures {
        aidl = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // TLS 1.3 key export for Wireless Debugging pairing (Apache 2.0).
    implementation("org.conscrypt:conscrypt-android:2.5.3")
    testImplementation("junit:junit:4.13.2")
}
