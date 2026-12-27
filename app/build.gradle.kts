plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

import java.util.Properties

// The app fetches all data through the self-hosted Express.js caching proxy
// (see proxy/ and docs/ESPN_MIGRATION.md). No API keys are used anywhere.
// Override the proxy URL in the git-ignored ".env" file: PROXY_BASE_URL=https://my-proxy.example.com/
val envFile = rootProject.file(".env")
val envProperties = Properties().apply {
    if (envFile.exists()) envFile.inputStream().use { load(it) }
}
val proxyBaseUrl: String = envProperties.getProperty("PROXY_BASE_URL") ?: "http://10.0.2.2:3000/"

// Release signing: read from git-ignored "keystore.properties" (storeFile is
// resolved against the project root), falling back to environment variables.
// See README "Release signing".
val signingProperties = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val signingStoreFile: String? = signingProperties.getProperty("storeFile")
    ?: System.getenv("EPL_UPLOAD_STORE_FILE")
val signingStorePassword: String? = signingProperties.getProperty("storePassword")
    ?: System.getenv("EPL_UPLOAD_STORE_PASSWORD")
val signingKeyAlias: String? = signingProperties.getProperty("keyAlias")
    ?: System.getenv("EPL_UPLOAD_KEY_ALIAS")
val signingKeyPassword: String? = signingProperties.getProperty("keyPassword")
    ?: System.getenv("EPL_UPLOAD_KEY_PASSWORD")

android {
    namespace = "com.example.eplmatchcenter"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.eplmatchcenter"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.2.1"

        buildConfigField("String", "PROXY_BASE_URL", "\"$proxyBaseUrl\"")
    }

    signingConfigs {
        create("release") {
            val storeFilePath = signingStoreFile
            if (storeFilePath != null) {
                storeFile = rootProject.file(storeFilePath)
                storePassword = signingStorePassword
                keyAlias = signingKeyAlias
                keyPassword = signingKeyPassword
            }
        }
    }

    buildTypes {
        release {
            // Minification disabled: R8 was crashing the release build at
            // startup while the debug build ran fine. The APK is ~9 MB —
            // correctness over size. Re-enable only with Gson/R8 keep rules
            // fully audited.
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (signingStoreFile != null) {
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
}

dependencies {
    // Compose UI (Material 3)
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // AndroidX core
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")

    // Glance (home-screen widget)
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.glance:glance-material3:1.1.1")

    // Preferences DataStore
    implementation("androidx.datastore:datastore-preferences:1.1.1")

    // WorkManager
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    // Network
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-gson:2.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")

    // Remote club crests for clubs without a bundled badge (Coil loads the
    // proxy-cached ESPN crest, e.g. promoted sides like Ipswich Town)
    implementation("io.coil-kt:coil-compose:2.7.0")

    // Coroutines
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
