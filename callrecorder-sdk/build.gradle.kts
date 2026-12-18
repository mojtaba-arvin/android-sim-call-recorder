plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
    id("io.github.tjokinen.android-bcv-bridge") version "0.2.0"
}

android {
    namespace = "com.mojtaba.simcallrecorder.sdk"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        minSdk = 24
        consumerProguardFiles("consumer-rules.pro")
        val shizukuCaptureEnabled = providers.gradleProperty("enableShizukuCallCapture")
            .map { it.toBoolean() }
            .getOrElse(true)
        buildConfigField("boolean", "ENABLE_SHIZUKU_CALL_CAPTURE", shizukuCaptureEnabled.toString())
    }

    buildFeatures {
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = false
        unitTests.all {
            it.maxHeapSize = "2g"
            it.jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
            // Keep test-level progress in CI logs so a bounded timeout identifies the
            // exact in-flight test instead of only reporting the Gradle task.
            it.testLogging.events = setOf(
                org.gradle.api.tasks.testing.logging.TestLogEvent.STARTED,
                org.gradle.api.tasks.testing.logging.TestLogEvent.PASSED,
                org.gradle.api.tasks.testing.logging.TestLogEvent.SKIPPED,
                org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED,
            )
            it.testLogging.exceptionFormat =
                org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }
}

androidBcvBridge {
    variant.set("release")
}

// BCV's AGP 9 bridge consumes the whole module and does not expose package filters.
// Filter its generated dump before either releaseApiCheck compares it or releaseApiDump
// copies it into the committed baseline. Keep the public facade and the legacy DTOs it
// still exposes; never freeze app, DI, data, or recording implementation classes.
val generatedReleaseAbiFile = layout.buildDirectory.file("bcv/${project.name}.api")
tasks.matching { it.name == "releaseApiBuild" }.configureEach {
    doLast {
        val generated = generatedReleaseAbiFile.get().asFile
        val blocks = generated.readText().trim().split(Regex("\\n\\s*\\n"))
        val filtered = blocks.filter { block ->
            val header = block.lineSequence().firstOrNull().orEmpty()
            val inScope = header.contains("com/mojtaba/simcallrecorder/sdk/") ||
                header.contains("com/mojtaba/simcallrecorder/domain/model/")
            val generatedBinding = listOf(
                "_Factory",
                "_MembersInjector",
                "HiltWrapper_",
                "_GeneratedInjector",
                "/BuildConfig",
                "/CaptureProviderBindings",
            ).any(header::contains)
            inScope && !generatedBinding
        }
        generated.writeText(filtered.joinToString("\n\n") + "\n")
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Room exports one schema JSON per database version. Debug and release KSP tasks share this
// directory, so concurrent execution can truncate/overwrite the same file. Serialize only these
// two schema-producing tasks; all unrelated Gradle work remains parallel.
tasks.matching { it.name == "kspReleaseKotlin" }.configureEach {
    mustRunAfter("kspDebugKotlin")
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    // Keep Hilt's metadata reader aligned with the Kotlin compiler (google/dagger#5190).
    ksp(libs.kotlin.metadata.jvm)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.datastore.preferences)
    ksp(libs.androidx.room.compiler)


    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
}
