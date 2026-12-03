plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.sms.wallet"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.sms.wallet"
        // Seed Vault requires API 31+; the virtual Seeker is API 36.
        minSdk = 31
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
            // Test wallet: signed with the debug key so `sms setup` can install it anywhere.
            signingConfig = signingConfigs.getByName("debug")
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
    // Jetpack Compose + Material 3 (dynamic color from the Seeker wallpaper)
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.19.0")
    // Mobile Wallet Adapter, wallet side (talks to dapps)
    implementation("com.solanamobile:mobile-wallet-adapter-walletlib:2.2.0")
    // Seed Vault Wallet API (keys + signing live in Seed Vault)
    implementation("com.solanamobile:seedvault-wallet-sdk:0.4.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("junit:junit:4.13.2")
}
