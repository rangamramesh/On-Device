plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.ramesh.gemmarouter"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }

    testOptions {
        // android.util.Log returns defaults in JVM unit tests instead of throwing
        unitTests.isReturnDefaultValues = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    // LiteRT-LM stays internal: apps only see the InferenceEngine API.
    implementation(libs.litertlm.android)
    implementation(libs.gson) // model catalog parsing
    implementation(libs.androidx.work.runtime) // background model downloads
    api(libs.kotlinx.coroutines.android) // Flow and StateFlow are part of the public API

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}
