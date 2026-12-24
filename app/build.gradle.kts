plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.jetbrains.kotlin.android)
}

android {
    namespace = "com.bikedate.carbos"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.bikedate.carbos"
        minSdk = 23
        targetSdk = 34
        versionCode = 13
        versionName = "2.2"
    }
    // Firma fija (siempre la misma) para que las actualizaciones se instalen encima
    signingConfigs {
        create("bikedate") {
            storeFile = rootProject.file("bikedate.keystore")
            storePassword = "bikedate"
            keyAlias = "bikedate"
            keyPassword = "bikedate"
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("bikedate")
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }
}

dependencies {
    implementation(project(":lib"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.kotlinx.coroutines.android)
}
