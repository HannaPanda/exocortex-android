plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Release identity comes from outside the repository: the release workflow passes
// version properties and signing environment variables. Nothing secret lives here.
val exoVersionCode = providers.gradleProperty("exo.versionCode").map(String::toInt).orElse(1)
val exoVersionName = providers.gradleProperty("exo.versionName").orElse("0.1.0-dev")
val releaseStoreFile = providers.environmentVariable("EXO_SIGNING_STORE_FILE")

android {
    namespace = "io.github.hannapanda.exocortex"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "io.github.hannapanda.exocortex"
        minSdk = 31
        targetSdk = 37
        versionCode = exoVersionCode.get()
        versionName = exoVersionName.get()
    }

    signingConfigs {
        if (releaseStoreFile.isPresent) {
            create("release") {
                storeFile = file(releaseStoreFile.get())
                storePassword = providers.environmentVariable("EXO_SIGNING_STORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("EXO_SIGNING_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("EXO_SIGNING_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
        }
        release {
            isMinifyEnabled = false
            // Unsigned when the signing variables are absent (local builds, PR checks).
            signingConfig = signingConfigs.findByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.browser)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.okhttp.tls)
}
