import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val versionProps = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }

// The company's staff VPN page (PFCentral). Comes from the CI secret CFBTEL_PORTAL_URL, so the host name is never
// in the public source. Administrators can also set it with managed app settings ("portal_url").
val portalUrl: String = (System.getenv("CFBTEL_PORTAL_URL") ?: (findProperty("cfbtel.portalUrl") as String?) ?: "").trim().trimEnd('/')

// Release signing: a PKCS#12 key store made by CFBTEL (see README). Without it, release builds use the debug key
// so CI can still install and test them; the release workflow refuses to publish those.
val keystorePath: String? = System.getenv("CFBTEL_KEYSTORE")?.takeIf { it.isNotBlank() && file(it).exists() }

android {
    namespace = "com.cfbtel.vpn"
    // Compose 1.13 needs the Android 37.1+ SDK to compile against; the app still targets Android 16 (API 36).
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.cfbtel.vpn"
        minSdk = 26
        targetSdk = 36
        versionCode = versionProps.getProperty("versionCode").toInt()
        versionName = versionProps.getProperty("versionName")
        buildConfigField("String", "PORTAL_URL", "\"$portalUrl\"")
        buildConfigField("String", "RELEASE_REPO", "\"cfbtel/cfbtel-vpn-android\"")
        buildConfigField("String", "SUPPORT_EMAIL", "\"help@cfbtel.com\"")
    }

    signingConfigs {
        if (keystorePath != null) {
            create("cfbtel") {
                storeFile = file(keystorePath)
                storeType = "pkcs12"
                storePassword = System.getenv("CFBTEL_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("CFBTEL_KEY_ALIAS") ?: "cfbtel-vpn"
                keyPassword = System.getenv("CFBTEL_KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("cfbtel") ?: signingConfigs.getByName("debug")
        }
        debug {
            applicationIdSuffix = ""
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs.useLegacyPackaging = false
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "DebugProbesKt.bin")
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        // VectorPath: the CFBTEL logo paths are long by design. ObsoleteSdkInt: AAPT needs the adaptive icon in mipmap-anydpi-v26.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion", "OldTargetApi", "VectorPath", "ObsoleteSdkInt")
    }

    dependenciesInfo {
        // No Google-encrypted dependency block: the APK is published on GitHub, not only on Google Play.
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    implementation("com.wireguard.android:tunnel:1.0.20260102")

    val composeBom = platform("androidx.compose:compose-bom:2026.11.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.browser:browser:1.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517") // the real org.json (Android's is a stub in unit tests)
    debugImplementation("androidx.compose.ui:ui-tooling")
}
