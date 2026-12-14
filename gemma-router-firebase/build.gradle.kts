plugins {
    alias(libs.plugins.android.library)
    `maven-publish`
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
    implementation(libs.firebase.firestore) // opt-in anonymous benchmark sharing

    testImplementation(libs.junit)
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
                artifactId = "gemma-router-firebase"
                pom {
                    name.set("gemma-router-firebase")
                    description.set("Cloud fallback for Gemma Router through Firebase AI Logic (Gemini).")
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
