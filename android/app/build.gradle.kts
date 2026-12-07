import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Load optional public config overrides from repo root .env (never private secrets!)
val envProps = Properties().apply {
    val envFile = rootProject.file("../.env")
    if (envFile.exists()) {
        envFile.forEachLine { line ->
            val t = line.trim()
            if (t.isNotEmpty() && !t.startsWith("#") && t.contains("=")) {
                val (k, v) = t.split("=", limit = 2)
                put(k.trim(), v.trim())
            }
        }
    }
}

fun pubCfg(key: String, fallback: String): String =
    (envProps.getProperty(key) ?: System.getenv(key) ?: fallback).replace("\"", "\\\"")

// Load optional personal release keystore config from android/keystore.properties (gitignored!)
val keystoreProps = Properties().apply {
    val ksPropsFile = rootProject.file("keystore.properties")
    if (ksPropsFile.exists()) {
        ksPropsFile.inputStream().use { load(it) }
    }
}

android {
    namespace = "com.codereel.app"
    compileSdk = 35
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "com.codereel.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("String", "API_BASE_URL", "\"${pubCfg("API_BASE_URL", "https://api.example.com")}\"")
        buildConfigField(
            "boolean",
            "MOCK_BACKEND",
            pubCfg("CODEREEL_MOCK_BACKEND", pubCfg("HYPEFRAME_MOCK_BACKEND", "true"))
        )
        buildConfigField("String", "AUTH_REDIRECT_URI", "\"${pubCfg("AUTH_REDIRECT_URI", "codereel://masuk")}\"")
        buildConfigField("String", "OPENROUTER_REDIRECT_URI", "\"${pubCfg("OPENROUTER_REDIRECT_URI", "codereel://oauth")}\"")
        buildConfigField("String", "COMMUNITY_URL", "\"${pubCfg("COMMUNITY_URL", "https://example.com/community")}\"")
        buildConfigField("String", "APP_HOMEPAGE_URL", "\"${pubCfg("APP_HOMEPAGE_URL", "https://example.com")}\"")

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    signingConfigs {
        if (keystoreProps.getProperty("storeFile") != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // Personal self-hosted sideloaded APK (not Play Store): keep debuggable=true matching
            // HypeFrame-0.34 so Android Zygote keeps PR_SET_DUMPABLE=1 and PRoot ptrace(PEEKDATA)
            // succeeds on hardened OEM ARM64 Android 14-16 kernels (HyperOS/MIUI/ColorOS/OneUI).
            isDebuggable = true
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.10.01"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.6")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.browser:browser:1.8.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("net.java.dev.jna:jna:5.14.0@aar")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
