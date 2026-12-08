plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

// Signing comes from the environment (GitHub secrets). Without it the debug key is used.
val keystorePath: String? = System.getenv("SIGNING_KEYSTORE_FILE")?.takeIf { it.isNotBlank() }
val keystorePassword: String? = System.getenv("SIGNING_PASSWORD")?.takeIf { it.isNotBlank() }

android {
    namespace = "com.personal.omnistore"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.personal.omnistore"
        minSdk = 26
        targetSdk = 35
        versionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1
        versionName = "1.0.${System.getenv("GITHUB_RUN_NUMBER") ?: "0"}"
    }

    // The app is English only, so translations bundled in libraries are dropped.
    androidResources {
        localeFilters += listOf("en")
    }

    signingConfigs {
        if (keystorePath != null && keystorePassword != null) {
            create("personal") {
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                keyAlias = "omnistore"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        release {
            // Shrinking removes unused library code and resources, the biggest saving in size.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("personal") ?: signingConfigs.getByName("debug")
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
    }
    packaging {
        resources.excludes += setOf(
            "META-INF/{AL2.0,LGPL2.1}",
            "META-INF/DEPENDENCIES",
            "DebugProbesKt.bin",
            "kotlin-tooling-metadata.json",
        )
    }
    lint {
        // QUERY_ALL_PACKAGES is intentional: this app is never published to a store.
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.gson)
    implementation(libs.gplayapi)
    implementation(libs.coil.compose)

    testImplementation(libs.junit)
}
