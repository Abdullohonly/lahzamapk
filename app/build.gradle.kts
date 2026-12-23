plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Versiya GitHub Actions'dan keladi (har pushda +1). Lokal buildda 1.
val vCode = (project.findProperty("versionCode") as String?)?.toIntOrNull() ?: 1
val vName = (project.findProperty("versionName") as String?) ?: "1.0.$vCode"

android {
    namespace = "uz.lahzam.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "uz.lahzam.app"
        minSdk = 24
        targetSdk = 35
        versionCode = vCode
        versionName = vName
        buildConfigField("String", "SITE_URL", "\"https://app.lahzam.uz/\"")
        buildConfigField("String", "SITE_HOST", "\"app.lahzam.uz\"")
        buildConfigField("String", "UPDATE_API", "\"https://api.github.com/repos/Abdullohonly/lahzamapk/releases/latest\"")
        buildConfigField("String", "APK_URL", "\"https://github.com/Abdullohonly/lahzamapk/releases/latest/download/Lahzam.apk\"")
    }

    signingConfigs {
        create("release") {
            val ks = System.getenv("LAHZAM_KEYSTORE")
            if (!ks.isNullOrBlank() && file(ks).exists()) {
                storeFile = file(ks)
                storePassword = System.getenv("LAHZAM_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("LAHZAM_KEY_ALIAS")
                keyPassword = System.getenv("LAHZAM_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            val rel = signingConfigs.getByName("release")
            signingConfig = if (rel.storeFile != null) rel else signingConfigs.getByName("debug")
        }
    }

    buildFeatures { buildConfig = true }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    packaging { resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" } }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-ktx:1.9.3")
    implementation("androidx.webkit:webkit:1.12.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
}
