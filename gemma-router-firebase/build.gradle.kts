plugins {
    alias(libs.plugins.android.library)
}

// Optional add-on: the cloud fallback through Firebase AI Logic (Gemini).
// Kept out of :gemma-router so apps that are on-device only don't pull in Firebase.
android {
    namespace = "com.ramesh.gemmarouter.firebase"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    api(project(":gemma-router"))
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.ai)
    implementation(libs.firebase.common) // FirebaseApp, to check whether Firebase is configured

    testImplementation(libs.junit)
}
