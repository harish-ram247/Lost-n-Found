import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    // Reads app/google-services.json (git-ignored; CI writes a placeholder)
    alias(libs.plugins.google.services)
}

// Release signing: android/keystore.properties (git-ignored) names the key file and its passwords.
// Without it the release build is unsigned, so CI and other machines still build.
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "com.lostnfound.app"
    // Compose 1.13 needs Android API 37.1 or later to compile against.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        // Final before the first Play Store upload: it can never change after that.
        applicationId = "com.lostnfound.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"

        // Shown in sign-up hints. The server enforces the real rule (ALLOWED_EMAIL_DOMAINS).
        buildConfigField("String", "CAMPUS_EMAIL_DOMAIN", "\"citchennai.net\"")
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                storeFile = file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                // keytool makes PKCS12 key stores, which have one password for the store and its key.
                keyPassword = keystoreProps.getProperty("storePassword")
            }
        }
    }

    buildTypes {
        debug {
            // A phone connected with USB or wireless debugging, after `adb reverse tcp:8080 tcp:8080`:
            // the phone's localhost:8080 is tunnelled to the laptop's port 8080.
            buildConfigField("String", "API_BASE_URL", "\"http://localhost:8080/\"")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
            // The server the installed app talks to: lostnfound.releaseApiUrl in gradle.properties
            // (the laptop through ngrok for demos, a VM later; docs/demo.md)
            val apiUrl = providers.gradleProperty("lostnfound.releaseApiUrl").get()
            buildConfigField("String", "API_BASE_URL", "\"$apiUrl\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    // Hilt 2.61 can't read Kotlin 2.5 class metadata; give its Java processing step a current reader.
    // Remove when a Hilt release supports Kotlin 2.5 (see dev log, 2026-12-03).
    annotationProcessor(libs.kotlin.metadata.jvm)
    implementation(libs.androidx.hilt.viewmodel.compose)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.messaging)
    implementation(libs.firebase.installations)
    implementation(libs.kotlinx.coroutines.play.services)

    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    // Photos: Coil loads images (through our OkHttp client, so requests carry the sign-in token);
    // ExifInterface reads which way up a photo was taken.
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.exifinterface)

    // Frosted glass: Compose can blur a view itself but not what's behind it, so Haze does that
    // (real blur on Android 12+, a translucent tint before). Decision 0037.
    implementation(libs.haze.blur)
    implementation(libs.haze.blur.materials)
    implementation(libs.haze.glass)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
