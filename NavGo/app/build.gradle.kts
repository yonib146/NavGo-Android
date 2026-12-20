
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.example.offlinetransit"

    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.offlinetransit"
        minSdk = 28
        targetSdk = 37
        versionCode = 15
        versionName = "1.8.0-dev"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf(
                    "androidx.**",
                    "kotlin.**",
                    "kotlinx.**"
                )
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")

    // אייקונים
    implementation("androidx.compose.material:material-icons-extended:1.6.4")

    // מפות וקטוריות
    implementation("org.maplibre.gl:android-sdk:11.0.0")
    implementation("org.nanohttpd:nanohttpd:2.3.1")

    // BRouter 1.7.10 routing core. JitPack builds the upstream core module
    // together with its mapaccess/expressions/codec/util project dependencies.
    implementation("com.github.abrensch.brouter:brouter-core:v1.7.10")

    // מיקום GPS
    implementation("com.google.android.gms:play-services-location:21.2.0")

    // תאימות לאנדרואיד
    implementation("androidx.appcompat:appcompat:1.6.1")

    testImplementation(libs.junit)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)

    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
