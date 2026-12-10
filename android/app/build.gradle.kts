import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "io.github.mr3sepz.wristpad"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.mr3sepz.wristpad"
        minSdk = 28
        targetSdk = 35
        versionCode = 5
        versionName = "0.4.1"
    }

    // Fester Schlüssel, damit sich jede neue Version über die alte installieren lässt.
    // Der Schlüssel liegt öffentlich im Repo (Hobbyprojekt). Für eine Store-Veröffentlichung
    // stattdessen einen geheimen Schlüssel über die Umgebungsvariablen WRISTPAD_KEYSTORE,
    // WRISTPAD_KEYSTORE_PASSWORD und WRISTPAD_KEY_ALIAS übergeben (z. B. aus GitHub-Secrets).
    signingConfigs {
        create("wristpad") {
            storeFile = file(System.getenv("WRISTPAD_KEYSTORE") ?: rootProject.file("wristpad.keystore").path)
            storePassword = System.getenv("WRISTPAD_KEYSTORE_PASSWORD") ?: "wristpad-public"
            keyAlias = System.getenv("WRISTPAD_KEY_ALIAS") ?: "wristpad"
            keyPassword = System.getenv("WRISTPAD_KEYSTORE_PASSWORD") ?: "wristpad-public"
        }
    }

    buildFeatures {
        buildConfig = true
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("wristpad")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("wristpad")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

// Keine Abhängigkeiten: nur das Android-Framework.
