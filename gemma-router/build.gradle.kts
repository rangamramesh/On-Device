plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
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

// Publishing (T27): ./gradlew publishToMavenLocal. Coordinates: GROUP and VERSION_NAME in gradle.properties.
android {
    publishing {
        singleVariant("release") {
            withSourcesJar()
        }
    }
}

group = providers.gradleProperty("GROUP").get()
version = providers.gradleProperty("VERSION_NAME").get()

afterEvaluate {
    publishing {
        publications {
            create<MavenPublication>("release") {
                from(components["release"])
                artifactId = "gemma-router"
                pom {
                    name.set("gemma-router")
                    description.set("Run Gemma on Android with LiteRT-LM: picks the right model per phone, benchmarks it, and falls back to the cloud.")
                    url.set("https://github.com/rangamramesh/On-Device")
                    licenses {
                        license {
                            name.set("Apache License 2.0")
                            url.set("https://www.apache.org/licenses/LICENSE-2.0")
                        }
                    }
                    developers {
                        developer {
                            id.set("rangamramesh")
                            name.set("Ramesh Rangam")
                        }
                    }
                    scm {
                        url.set("https://github.com/rangamramesh/On-Device")
                    }
                }
            }
        }
    }
}
