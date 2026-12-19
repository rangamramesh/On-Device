plugins {
    alias(libs.plugins.android.library)
}

// Home-care documentation: on-device speech recognition (sherpa-onnx), visit-report extraction
// with Gemma (via :gemma-router), validation and evaluation.
// Code under com.ramesh.care.core is plain Kotlin (no Android) and is unit-tested on the JVM.
android {
    namespace = "com.ramesh.care"
    compileSdk = 36

    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
    implementation(project(":gemma-router"))
    implementation(libs.sherpa.onnx)
    implementation(libs.gson)
    implementation(libs.androidx.work.runtime)
    api(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
}
