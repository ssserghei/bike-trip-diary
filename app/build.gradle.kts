plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "md.serghei.tripdiary"
    compileSdk = 35

    defaultConfig {
        // Where the mailbox of parties lives (see server/): links to this address open the app. Empty: no mailbox
        val mailbox = "rucksaga.ssserghei.workers.dev"
        buildConfigField("String", "MAILBOX", if (mailbox.isEmpty()) "\"\"" else "\"https://$mailbox\"")
        manifestPlaceholders["mailbox"] = mailbox.ifEmpty { "mailbox.invalid" }
        applicationId = "md.serghei.tripdiary"
        minSdk = 29
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }

    // A fixed key, kept in the repository, so that every new build installs
    // over the previous one without losing the diary data.
    signingConfigs {
        create("fixed") {
            storeFile = file("tripdiary.keystore")
            storePassword = "tripdiary"
            keyAlias = "tripdiary"
            keyPassword = "tripdiary"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("fixed")
        }
        debug {
            signingConfig = signingConfigs.getByName("fixed")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
        freeCompilerArgs += listOf(
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
        )
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("org.osmdroid:osmdroid-android:6.1.20")
    implementation("org.osmdroid:osmdroid-mapsforge:6.1.20")
    // Reading points of interest from the offline map file
    implementation("org.mapsforge:mapsforge-core:0.21.0")
    implementation("org.mapsforge:mapsforge-map:0.21.0")
    implementation("org.mapsforge:mapsforge-map-reader:0.21.0")
    // Offline exchange with companions nearby (Bluetooth / Wi-Fi Direct)
    implementation("com.google.android.gms:play-services-nearby:19.3.0")
    // The invitation link as a QR code
    implementation("com.google.zxing:core:3.5.3")
    // Music and audiobooks in the background: the notification, the locked screen, headset buttons
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-session:1.8.0")
    testImplementation("junit:junit:4.13.2")
}
