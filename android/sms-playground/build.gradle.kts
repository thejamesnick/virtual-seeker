plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.sms.playground"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.sms.playground"
        minSdk = 33          // java.security Ed25519 (signature checks) needs API 33+
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            // Shrink: drops the unused Material icons (otherwise ~45 MB)
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")   // test app
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Ed25519 signature checks (lightweight API only; R8 drops the rest)
    implementation("org.bouncycastle:bcprov-jdk18on:1.80")
    // Jetpack Compose + Material 3 (dynamic color from the Seeker wallpaper)
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.0")
    // Mobile Wallet Adapter, dApp side (the low-level client supports any chain id, incl. solana:localnet)
    implementation("com.solanamobile:mobile-wallet-adapter-clientlib:2.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("junit:junit:4.13.2")
}
