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
        // The signature check is only switched on for builds signed with the release key.
        buildConfigField("boolean", "OFFICIAL_CHECK", (!System.getenv("KEYSTORE_FILE").isNullOrEmpty()).toString())
        versionCode = 30
        versionName = "3.0.0"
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
        compose = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi"
        )
    }
}
dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.savedstate:savedstate-ktx:1.2.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
     implementation("androidx.compose.material:material-icons-extended:1.7.8")
}
