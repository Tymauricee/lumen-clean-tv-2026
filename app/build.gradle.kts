plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.lumen.launcher"
    compileSdk = 34

    defaultConfig {
        applicationId = "app.lumen.launcher"
        // built for the Horizon Pro (Android 11); 29 is the lowest level all calls need
        minSdk = 29
        targetSdk = 34
        versionCode = 2
        versionName = "2.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    lint {
        abortOnError = true
        checkReleaseBuilds = true
        warningsAsErrors = false
    }
    testOptions {
        // plain JVM tests: android.util.Log and friends return defaults instead of throwing
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    testImplementation("junit:junit:4.13.2")
    // the real org.json for tests (the Android one is only a stub on the JVM)
    testImplementation("org.json:json:20240303")
}
