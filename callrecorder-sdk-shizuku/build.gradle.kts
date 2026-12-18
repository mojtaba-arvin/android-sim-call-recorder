plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
    id("io.github.tjokinen.android-bcv-bridge") version "0.2.0"
}

android {
    namespace = "com.mojtaba.simcallrecorder.sdk.shizuku"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
    }

    buildFeatures {
        aidl = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }
}

androidBcvBridge {
    variant.set("release")
}

// The optional artifact exports only its explicit Shizuku control contract.
// Provider implementations, AIDL and Hilt bindings remain outside the public ABI.
val generatedReleaseAbiFile = layout.buildDirectory.file("bcv/${project.name}.api")
tasks.matching { it.name == "releaseApiBuild" }.configureEach {
    doLast {
        val generated = generatedReleaseAbiFile.get().asFile
        val blocks = generated.readText().trim().split(Regex("\\n\\s*\\n"))
        val filtered = blocks.filter { block ->
            val header = block.lineSequence().firstOrNull().orEmpty()
            val inScope = header.contains("com/mojtaba/simcallrecorder/sdk/shizuku/")
            val generatedBinding = listOf(
                "_Factory",
                "_MembersInjector",
                "HiltWrapper_",
                "_GeneratedInjector",
                "/BuildConfig",
                "ShizukuCaptureBindings",
            ).any(header::contains)
            inScope && !generatedBinding
        }
        generated.writeText(filtered.joinToString("\\n\\n") + "\\n")
    }
}

dependencies {
    api(project(":callrecorder-sdk"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.shizuku.api)
    implementation(libs.shizuku.provider)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    // Keep Hilt's metadata reader aligned with the Kotlin compiler (google/dagger#5190).
    ksp(libs.kotlin.metadata.jvm)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
}
