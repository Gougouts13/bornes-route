import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val cle = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "fr.rv.bornes"
    compileSdk = 35

    defaultConfig {
        applicationId = "fr.rv.bornes"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "1.9"
        // Dépôt GitHub où sont publiées les nouvelles versions (étiquette « v<versionCode> »)
        buildConfigField("String", "DEPOT", "\"Gougouts13/bornes-route\"")
    }

    signingConfigs {
        create("release") {
            storeFile = rootProject.file(cle.getProperty("storeFile", "keystore/bornes.jks"))
            storePassword = cle.getProperty("storePassword")
            keyAlias = cle.getProperty("keyAlias")
            keyPassword = cle.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Sans la clé (compilation sur GitHub), l'APK sort non signé.
            if (cle.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { buildConfig = true }
    kotlinOptions { jvmTarget = "17" }

    testOptions {
        unitTests.all {
            // -PcsvIrve=<fichier> : regénère assets/bornes.json depuis la base nationale
            it.systemProperty("csvIrve", (project.findProperty("csvIrve") ?: "").toString())
            it.systemProperty("assets", file("src/main/assets").path)
            it.testLogging.showStandardStreams = true
            it.outputs.upToDateWhen { false }
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.webkit:webkit:1.12.1")
    testImplementation("junit:junit:4.13.2")
}
