plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
}

private val standaloneApplicationId = "com.mojtaba.simcallrecorder"
private val ghifApplicationId = providers.gradleProperty("ghifApplicationId").orNull
private val ghifAppName = providers.gradleProperty("ghifAppName").orNull
private val ghifBrandPrimary = providers.gradleProperty("ghifBrandPrimary").orNull
private val ghifBrandOnPrimary = providers.gradleProperty("ghifBrandOnPrimary").orNull
private val ghifBrandSecondary = providers.gradleProperty("ghifBrandSecondary").orNull
private val ghifBrandResDir = providers.gradleProperty("ghifBrandResDir").orNull?.let(rootProject::file)
private val ghifApiBaseUrl = providers.gradleProperty("ghifApiBaseUrl").orNull
private val ghifClientId = providers.gradleProperty("ghifClientId").orNull

private val releaseSigningEnvironment = listOf(
    "ANDROID_KEYSTORE_PATH",
    "ANDROID_KEYSTORE_PASSWORD",
    "ANDROID_KEY_ALIAS",
    "ANDROID_KEY_PASSWORD",
).associateWith { providers.environmentVariable(it).orNull?.takeIf(String::isNotBlank) }

private val releaseSigningConfigured = releaseSigningEnvironment.values.all { !it.isNullOrBlank() }

val verifyReleaseSigningInputs = tasks.register("verifyReleaseSigningInputs") {
    group = "verification"
    description = "Fails closed unless the production APK signing keystore and credentials are present."

    doLast {
        val missing = releaseSigningEnvironment.filterValues { it.isNullOrBlank() }.keys
        if (missing.isNotEmpty()) {
            throw GradleException(
                "APP_RELEASE_SIGNING_INPUTS_MISSING: configure all required environment variables: ${missing.joinToString()}",
            )
        }
        val keystorePath = releaseSigningEnvironment.getValue("ANDROID_KEYSTORE_PATH")!!
        if (!file(keystorePath).isFile) {
            throw GradleException("APP_RELEASE_KEYSTORE_NOT_FOUND: configured keystore file is not present.")
        }
    }
}

val verifyGhifBrandInputs = tasks.register("verifyGhifBrandInputs") {
    group = "verification"
    description = "Validates owner-supplied Ghif identity, palette and launcher resources before packaging."

    doLast {
        val errors = mutableListOf<String>()
        val applicationId = ghifApplicationId?.trim().orEmpty()
        val appName = ghifAppName?.trim().orEmpty()
        val primary = ghifBrandPrimary?.trim().orEmpty()
        val onPrimary = ghifBrandOnPrimary?.trim().orEmpty()
        val secondary = ghifBrandSecondary?.trim().orEmpty()
        val resourceDirectory = ghifBrandResDir

        if (applicationId != ghifApplicationId) {
            errors += "ghifApplicationId must not contain surrounding whitespace."
        }
        if (!applicationId.matches(Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$"))) {
            errors += "ghifApplicationId must be a valid Android application ID."
        } else if (applicationId == standaloneApplicationId) {
            errors += "ghifApplicationId must differ from the standalone application ID."
        }
        if (appName.isBlank() || appName.length > 30 || appName != ghifAppName || appName.any { Character.isISOControl(it) }) {
            errors += "ghifAppName must be a non-empty display name of at most 30 printable characters without surrounding whitespace."
        }
        if (primary != ghifBrandPrimary || onPrimary != ghifBrandOnPrimary || secondary != ghifBrandSecondary) {
            errors += "Ghif color properties must not contain surrounding whitespace."
        }
        val colorPattern = Regex("^#[0-9A-Fa-f]{6}$")
        if (!primary.matches(colorPattern)) errors += "ghifBrandPrimary must be an #RRGGBB color."
        if (!onPrimary.matches(colorPattern)) errors += "ghifBrandOnPrimary must be an #RRGGBB color."
        if (!secondary.matches(colorPattern)) errors += "ghifBrandSecondary must be an #RRGGBB color."

        if (resourceDirectory == null || !resourceDirectory.isDirectory) {
            errors += "ghifBrandResDir must point to an existing Android res directory."
        } else {
            if (!resourceDirectory.resolve("mipmap-anydpi-v26/ic_launcher.xml").isFile) {
                errors += "ghifBrandResDir must provide mipmap-anydpi-v26/ic_launcher.xml."
            }
            val legacyLauncherExists = resourceDirectory.listFiles().orEmpty()
                .filter { it.isDirectory && it.name.startsWith("mipmap-") && it.name != "mipmap-anydpi-v26" }
                .any { directory ->
                    directory.listFiles().orEmpty().any { candidate ->
                        candidate.nameWithoutExtension == "ic_launcher" &&
                            candidate.extension.lowercase() in setOf("xml", "png", "webp")
                    }
                }
            if (!legacyLauncherExists) {
                errors += "ghifBrandResDir must provide a density-specific mipmap/ic_launcher fallback."
            }
        }

        val apiBaseUrl = ghifApiBaseUrl?.trim().orEmpty()
        val clientId = ghifClientId?.trim().orEmpty()
        if (apiBaseUrl != ghifApiBaseUrl || clientId != ghifClientId) {
            errors += "Ghif public runtime configuration must not contain surrounding whitespace."
        }
        if (apiBaseUrl.isBlank() != clientId.isBlank()) {
            errors += "ghifApiBaseUrl and ghifClientId must be supplied together or both omitted."
        }
        if (apiBaseUrl.isNotBlank()) {
            val httpsUrlPattern =
                Regex("^https://[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?(?::[0-9]{1,5})?(?:/[^?#]*)?$")
            if (!apiBaseUrl.matches(httpsUrlPattern)) {
                errors += "ghifApiBaseUrl must be an HTTPS URL without embedded credentials, query or fragment."
            }
            if (!clientId.matches(Regex("^[A-Za-z0-9._:-]{1,128}$"))) {
                errors += "ghifClientId must be a public identifier of 1–128 safe characters."
            }
        }

        if (errors.isNotEmpty()) {
            throw GradleException(
                "GHIF_BRAND_INPUTS_INVALID: ${errors.joinToString(" ")} " +
                    "See docs/BUILDING.md for the required -Pghif... inputs.",
            )
        }
    }
}

android {
    namespace = "com.mojtaba.simcallrecorder"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = standaloneApplicationId
        minSdk = 24
        // Keep targetSdk 36 until Android 17 foreground-service and call-audio behavior is validated.
        targetSdk = 36
        versionCode = providers.gradleProperty("appVersionCode").map(String::toInt).getOrElse(2)
        versionName = providers.gradleProperty("appVersion").getOrElse("0.1.0-beta.1")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
        manifestPlaceholders["appLabel"] = "SIM Call Recorder"
        manifestPlaceholders["appIcon"] = "@drawable/ic_launcher"
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("standalone") {
            dimension = "distribution"
            applicationId = standaloneApplicationId
            manifestPlaceholders["appLabel"] = "SIM Call Recorder"
            manifestPlaceholders["appIcon"] = "@drawable/ic_launcher"
        }
        create("ghif") {
            dimension = "distribution"
            ghifApplicationId?.trim()?.takeIf(String::isNotBlank)?.let { applicationId = it }
            manifestPlaceholders["appLabel"] = ghifAppName?.trim()?.takeIf(String::isNotBlank) ?: "Ghif"
            manifestPlaceholders["appIcon"] = "@mipmap/ic_launcher"
            ghifBrandPrimary?.trim()?.takeIf(String::isNotBlank)?.let { resValue("color", "brand_primary", it) }
            ghifBrandOnPrimary?.trim()?.takeIf(String::isNotBlank)?.let { resValue("color", "brand_on_primary", it) }
            ghifBrandSecondary?.trim()?.takeIf(String::isNotBlank)?.let { resValue("color", "brand_secondary", it) }
            manifestPlaceholders["ghifApiBaseUrl"] = ghifApiBaseUrl?.trim().orEmpty()
            manifestPlaceholders["ghifClientId"] = ghifClientId?.trim().orEmpty()
        }
    }

    if (ghifBrandResDir != null) {
        sourceSets.getByName("ghif").res.srcDir(ghifBrandResDir)
    }

    signingConfigs {
        create("production") {
            if (releaseSigningConfigured) {
                storeFile = file(releaseSigningEnvironment.getValue("ANDROID_KEYSTORE_PATH")!!)
                storePassword = releaseSigningEnvironment.getValue("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = releaseSigningEnvironment.getValue("ANDROID_KEY_ALIAS")
                keyPassword = releaseSigningEnvironment.getValue("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        getByName("release") {
            // Never fall back to the debug certificate or produce an unsigned production APK.
            signingConfig = if (releaseSigningConfigured) signingConfigs.getByName("production") else null
        }
    }

    buildFeatures {
        compose = true
        resValues = true
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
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
        }
    }
}

// Any Ghif variant must prove that its real, owner-supplied identity and assets exist.
// The standalone variant remains buildable without any Ghif properties.
tasks.configureEach {
    if (name.startsWith("preGhif")) {
        dependsOn(verifyGhifBrandInputs)
    }
    if (
        name.endsWith("Release") &&
        (
            name.startsWith("validateSigning") ||
                name.startsWith("package") ||
                name.startsWith("bundle") ||
                name.startsWith("assemble")
            )
    ) {
        dependsOn(verifyReleaseSigningInputs)
    }
}

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(project(":callrecorder-sdk"))
    implementation(project(":callrecorder-sdk-shizuku"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.android)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    // The app owns the Hilt application component; SDK bindings are contributed by the library.
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(libs.androidx.media3.exoplayer)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)

    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.rules)
}
