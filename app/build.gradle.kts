import groovy.json.JsonSlurper
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    val keystorePropsFile = rootProject.file("keystore.properties")
    val keystoreProps = Properties()
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { keystoreProps.load(it) }
    }

    namespace = "com.iskcon.bbt"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.iskcon.bbt"
        minSdk = 26
        targetSdk = 36
        versionCode = 51
        versionName = "2.23.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Two apps from one codebase: "prod" (live server) and "staging" ("BBT Test", test server, installs alongside).
    flavorDimensions += "env"
    productFlavors {
        create("prod") {
            dimension = "env"
            resValue("string", "app_name", "BBT Application")
            buildConfigField("String", "API_BASE", "\"https://api.brihatmridangavidyalaya.com\"")
            buildConfigField("String", "ENV", "\"prod\"")
            // Phone notifications: the values Firebase reads at start. Without the file the app works, only without them.
            val firebase = file("google-services.json")
            if (firebase.exists()) {
                val json = JsonSlurper().parse(firebase) as Map<*, *>
                val project = json["project_info"] as Map<*, *>
                val client = (json["client"] as List<*>).first() as Map<*, *>
                resValue("string", "project_id", project["project_id"] as String)
                resValue("string", "gcm_defaultSenderId", project["project_number"] as String)
                resValue("string", "google_app_id", (client["client_info"] as Map<*, *>)["mobilesdk_app_id"] as String)
                resValue("string", "google_api_key", ((client["api_key"] as List<*>).first() as Map<*, *>)["current_key"] as String)
            } else logger.warn("app/google-services.json is missing: this build has no phone notifications")
        }
        create("staging") {
            dimension = "env"
            applicationIdSuffix = ".staging"
            versionNameSuffix = "-test"
            resValue("string", "app_name", "BBT Test")
            buildConfigField("String", "API_BASE", "\"https://staging-api.brihatmridangavidyalaya.com\"")
            buildConfigField("String", "ENV", "\"staging\"")
        }
    }

    signingConfigs {
        create("release") {
            if (keystoreProps.isNotEmpty()) {
                storeFile = file(keystoreProps["storeFile"] as String)
                storePassword = keystoreProps["storePassword"] as String
                keyAlias = keystoreProps["keyAlias"] as String
                keyPassword = keystoreProps["keyPassword"] as String
            }
        }
    }
    buildTypes {
        release {
            // Play asks for smaller, optimised code. Only code is shrunk: the Firebase values are texts looked up by name,
            // so unused resources are not removed.
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (keystoreProps.isNotEmpty()) {
                signingConfig = signingConfigs.getByName("release")
            }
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
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.androidx.navigation.compose)
    // Local UPI QR rendering from Razorpay payload (avoids downloading the branded banner PNG).
    implementation("com.google.zxing:core:3.5.3")
    // Camera barcode scanning via Google Play services (no camera permission; UI provided by Play services).
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
    // Login code by WhatsApp: the message shows an "Autofill" button that hands the code to this app.
    implementation("com.whatsapp.otp:whatsapp-otp-android-sdk:1.0.0")
    // In-app scan screen (Phase 9): CameraX preview + ML Kit barcode detection (Play services model, small APK).
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")
    implementation("com.google.android.gms:play-services-mlkit-barcode-scanning:18.3.1")

    // Phone notifications (Push.kt).
    implementation("com.google.firebase:firebase-messaging:24.1.2")

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
