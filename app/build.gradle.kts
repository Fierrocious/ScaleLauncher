plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val releaseKeystoreFile = System.getenv("KEYSTORE_FILE")
val releaseStorePassword = System.getenv("KEYSTORE_PASSWORD")
val releaseKeyPassword = System.getenv("KEY_PASSWORD")
val releaseKeyAlias = System.getenv("KEY_ALIAS")
val releaseKeystoreType = System.getenv("KEYSTORE_TYPE") ?: "PKCS12"

val isReleaseSigningConfigured = !releaseKeystoreFile.isNullOrBlank()

if (isReleaseSigningConfigured) {
    require(!releaseStorePassword.isNullOrBlank()) {
        "Missing KEYSTORE_PASSWORD."
    }

    require(!releaseKeyPassword.isNullOrBlank()) {
        "Missing KEY_PASSWORD."
    }

    require(!releaseKeyAlias.isNullOrBlank()) {
        "Missing KEY_ALIAS."
    }

    require(file(releaseKeystoreFile!!).isFile) {
        "Release keystore file does not exist."
    }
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
            isReleaseSigningConfigured.toString()
        )

        versionCode = 19
        versionName = "2.3.2"
    }

    signingConfigs {
        if (isReleaseSigningConfigured) {
            create("release") {
                storeFile = file(releaseKeystoreFile!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                storeType = releaseKeystoreType
            }
        }
    }

    buildTypes {
        getByName("release") {
            check(isReleaseSigningConfigured) {
                "Release signing credentials are required. Refusing to build an unsigned release APK."
            }

            signingConfig = signingConfigs.getByName("release")
        }
    }

    lint {
        checkReleaseBuilds = false
    }

    buildFeatures {
        aidl = true
        buildConfig = true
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
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
``` id="82419"
