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

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    // Exposed as `api` because apps call LiteRT-LM types (Conversation, Contents) directly for now.
    api(libs.litertlm.android)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}
