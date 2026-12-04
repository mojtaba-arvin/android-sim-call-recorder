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

// BCV's AGP 9 bridge consumes compiled class directories directly and does not expose
// package filters. Restrict its input to the SDK facade and the domain DTOs that the
// current legacy facade still exposes; never freeze app, DI, data, or recording internals.
val releaseAbiClasses = tasks.register<Sync>("prepareReleaseAbiClasses") {
    dependsOn("compileReleaseKotlin", "compileReleaseJavaWithJavac")
    from(provider { tasks.getByName("compileReleaseKotlin").outputs.files }) {
        include("com/mojtaba/simcallrecorder/sdk/**")
        include("com/mojtaba/simcallrecorder/domain/model/**")
        exclude("**/*_Factory.class")
        exclude("**/*_MembersInjector.class")
        exclude("**/HiltWrapper_*.class")
        exclude("**/*_GeneratedInjector.class")
        exclude("**/BuildConfig.class")
        exclude("**/CaptureProviderBindings.class")
    }
    from(provider { tasks.getByName("compileReleaseJavaWithJavac").outputs.files }) {
        include("com/mojtaba/simcallrecorder/sdk/**")
        include("com/mojtaba/simcallrecorder/domain/model/**")
        exclude("**/*_Factory.class")
        exclude("**/*_MembersInjector.class")
        exclude("**/HiltWrapper_*.class")
        exclude("**/*_GeneratedInjector.class")
        exclude("**/BuildConfig.class")
    }
    into(layout.buildDirectory.dir("abi-classes/release"))
}

tasks.matching { it.name == "releaseApiBuild" }.configureEach {
    dependsOn(releaseAbiClasses)
    (this as kotlinx.validation.KotlinApiBuildTask).inputClassesDirs.setFrom(
        releaseAbiClasses.map { it.destinationDir },
    )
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

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.datastore.preferences)
    ksp(libs.androidx.room.compiler)


    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
}
