plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
}

android {
    namespace = "com.mojtaba.simcallrecorder.consumer.shizuku"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.mojtaba.simcallrecorder.consumer.shizuku"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Independently consume the two published AARs; do not use project dependencies.
    implementation(files(rootProject.file("callrecorder-sdk/build/outputs/aar/callrecorder-sdk-release.aar")))
    implementation(files(rootProject.file("callrecorder-sdk-shizuku/build/outputs/aar/callrecorder-sdk-shizuku-release.aar")))
    implementation(libs.androidx.activity)
    implementation(libs.androidx.core.ktx)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    // Keep Hilt's metadata reader aligned with the Kotlin compiler (google/dagger#5190).
    ksp(libs.kotlin.metadata.jvm)
    implementation(libs.kotlinx.coroutines.core)
}

tasks.configureEach {
    if (name == "preBuild") {
        dependsOn(":callrecorder-sdk:assembleRelease")
        dependsOn(":callrecorder-sdk-shizuku:assembleRelease")
    }
}
