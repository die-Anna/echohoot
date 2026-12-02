import java.util.Properties

plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}

android {
    namespace = "at.fledermaus.detektor"
    compileSdk = 35

    defaultConfig {
        applicationId = "at.fledermaus.detektor"
        minSdk = 26
        // Beim Anheben von targetSdk die Zurück-Behandlung neu prüfen: Laut Android-Doku wird bei targetSdk 36 auf
        // Android 16 onBackPressed nicht mehr gerufen, wenn enableOnBackInvokedCallback nicht ausdrücklich "false" ist
        // (Manifest hat es). Dort ist das Attribut nur vorübergehend gedacht; dauerhaft wäre ein OnBackInvokedCallback
        // nötig. Quelle: developer.android.com/about/versions/16/behavior-changes-16, Abschnitt
        // „Migration or opt-out required for predictive back“.
        targetSdk = 35
        versionCode = 3
        versionName = "0.3"
    }

    // Signaturschlüssel liegt außerhalb des Repos: %USERPROFILE%\.fledermaus\signatur.properties
    // mit storeFile, storePassword, keyAlias, keyPassword (siehe app/SIGNATUR.md).
    // Fehlt die Datei, baut nur die Debug-Fassung.
    val signaturDatei = File(System.getProperty("user.home"), ".fledermaus/signatur.properties")
    val signatur = Properties().apply { if (signaturDatei.exists()) signaturDatei.inputStream().use { load(it) } }
    if (signaturDatei.exists()) {
        signingConfigs {
            create("release") {
                storeFile = File(signaturDatei.parentFile, signatur.getProperty("storeFile"))
                storePassword = signatur.getProperty("storePassword")
                keyAlias = signatur.getProperty("keyAlias")
                keyPassword = signatur.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (signaturDatei.exists()) signingConfig = signingConfigs.getByName("release")
        }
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
    testImplementation("junit:junit:4.13.2")
}
