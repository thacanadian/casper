plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.casper.ai"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.casper.ai"
        minSdk = 29
        manifestPlaceholders["appLabel"] = if (providers.gradleProperty("previewBuild").isPresent) "CASPER Preview" else "CASPER"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 37
        versionCode = 14
        versionName = "0.11.1"

        // CASPER is currently a private build for the user's modern Samsung device.
        // Restricting to arm64 keeps sherpa-onnx's native payload from multiplying across emulator ABIs.
        ndk {
            abiFilters += if (providers.gradleProperty("emulatorBuild").isPresent) "x86_64" else "arm64-v8a"
        }
    }

    buildTypes {
        getByName("debug") {
            if (providers.gradleProperty("previewBuild").isPresent) {
                applicationIdSuffix = ".preview"
                signingConfig = signingConfigs.getByName("debug").apply {
                    storeFile = rootProject.file(".signing/preview.keystore")
                }
            }
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "META-INF/DEPENDENCIES",
            "META-INF/LICENSE*",
            "META-INF/NOTICE*"
        )
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.06.01")
    implementation(composeBom)

    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.datastore:datastore-preferences:1.2.1")
    implementation("androidx.work:work-runtime-ktx:2.11.2")

    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.16.1")

    // Google Identity Services authorization for Gmail/Calendar/Drive/Contacts.
    implementation("com.google.android.gms:play-services-auth:21.6.0")

    // Always-on wake-word stack. The model itself is downloaded on demand rather than bundled.
    implementation("com.github.k2-fsa:sherpa-onnx:1.13.4")
    implementation("org.apache.commons:commons-compress:1.28.0")

    // Web research reader. Search providers remain swappable behind CASPER's research client.
    implementation("org.jsoup:jsoup:1.23.1")

    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("junit:junit:4.13.2")
    // Android's org.json classes are framework stubs in local JVM tests. Use the reference
    // implementation so parser tests exercise the same JSON behavior rather than returning stubs.
    testImplementation("org.json:json:20260719")
}

