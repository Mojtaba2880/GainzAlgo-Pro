plugins {
    id("com.android.application")
}

android {
    namespace = "com.moji.xauusd"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.moji.xauusd"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "0.3.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Installable free build: Android's generated debug certificate is used.
    // Emit both legacy v1/JAR and modern v2 signatures. Some OEM package
    // installers still reject v2-only APKs with a generic parse error.
    // No personal keystore, password, API key, or CI secret is required.
    signingConfigs {
        getByName("debug") {
            enableV1Signing = false
            enableV2Signing = true
        }
    }
    buildTypes {
        getByName("debug") {
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.13.0")
    // Bundled model: included at build time; no Play Services model download.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:core:1.6.1")
}
