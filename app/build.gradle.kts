import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt.android)
}

private val standaloneApplicationId = "com.mojtaba.simcallrecorder"
private val standaloneDebugVersionName = rootProject.file("app-debug/VERSION").readText().trim()
private val standaloneDebugVersionCode = rootProject.file("app-debug/VERSION_CODE").readText().trim().toInt()
private val ghifApplicationId = providers.gradleProperty("ghifApplicationId").orNull
private val ghifAppName = providers.gradleProperty("ghifAppName").orNull
private val ghifBrandPrimary = providers.gradleProperty("ghifBrandPrimary").orNull
private val ghifBrandOnPrimary = providers.gradleProperty("ghifBrandOnPrimary").orNull
private val ghifBrandSecondary = providers.gradleProperty("ghifBrandSecondary").orNull
private val ghifBrandResDir = providers.gradleProperty("ghifBrandResDir").orNull?.let(rootProject::file)
private val ghifBrandArchive = providers.gradleProperty("ghifBrandArchive").orNull?.let(rootProject::file)
private val ghifBrandSha256 = providers.gradleProperty("ghifBrandSha256").orNull
private val ghifBrandResourceDirectory = providers.gradleProperty("ghifBrandResourceDirectory").orNull
private val ghifShizukuPackaged = providers.gradleProperty("ghifShizukuPackaged").orNull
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

        val ghifVariantRequested = gradle.startParameter.taskNames.any { requestedTask ->
            val taskName = requestedTask.substringAfterLast(':')
            taskName.contains("Ghif") && !taskName.contains("GhifLocal")
        }
        if (ghifVariantRequested && ghifShizukuPackaged != "true") {
            errors += "ghifShizukuPackaged must be true for the current Ghif host source, which still exposes Shizuku UI and dependency types."
        }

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

        val archive = ghifBrandArchive
        val expectedArchiveSha256 = ghifBrandSha256?.trim().orEmpty()
        val archiveResourceDirectory = ghifBrandResourceDirectory?.trim().orEmpty()
        val sha256Pattern = Regex("^[a-f0-9]{64}$")
        if (archive == null || !archive.isFile) {
            errors += "ghifBrandArchive must point to the immutable Android ZIP archive from the pinned Ghif commit."
        }
        if (expectedArchiveSha256 != ghifBrandSha256 || !expectedArchiveSha256.matches(sha256Pattern)) {
            errors += "ghifBrandSha256 must be a lowercase 64-character SHA-256 digest from the Ghif profile."
        }
        if (
            archiveResourceDirectory != ghifBrandResourceDirectory ||
            archiveResourceDirectory.isBlank() ||
            archiveResourceDirectory.startsWith("/") ||
            archiveResourceDirectory.contains('\\') ||
            archiveResourceDirectory.split("/").any { it.isBlank() || it == "." || it == ".." }
        ) {
            errors += "ghifBrandResourceDirectory must be a safe relative path inside the Android ZIP archive."
        }
        if (archive != null && archive.isFile && expectedArchiveSha256.matches(sha256Pattern)) {
            try {
                if (archive.length() > 10_000_000L) {
                    errors += "ghifBrandArchive must not exceed 10 MB."
                } else {
                    val archiveBytes = archive.readBytes()
                    val actualArchiveSha256 = MessageDigest.getInstance("SHA-256")
                        .digest(archiveBytes)
                        .joinToString("") { "%02x".format(it) }
                    if (actualArchiveSha256 != expectedArchiveSha256) {
                        errors += "ghifBrandArchiveSha256 must match the exact ZIP file bytes before extraction."
                    } else {
                        ZipFile(archive).use { zip ->
                            val entries = mutableListOf<ZipEntry>()
                            val enumeration = zip.entries()
                            while (enumeration.hasMoreElements()) entries += enumeration.nextElement()
                            if (entries.size > 256) {
                                errors += "ghifBrandArchive must contain no more than 256 entries."
                            }
                            val seenPaths = mutableSetOf<String>()
                            val archivedResources = mutableMapOf<String, ZipEntry>()
                            var expandedBytes = 0L
                            entries.forEach { entry ->
                                val normalizedName = entry.name.removeSuffix("/")
                                val segments = normalizedName.split("/")
                                if (
                                    entry.name.startsWith("/") ||
                                    entry.name.contains('\\') ||
                                    segments.any { it.isBlank() || it == "." || it == ".." }
                                ) {
                                    errors += "ghifBrandArchive contains an unsafe ZIP entry path."
                                } else if (!seenPaths.add(normalizedName)) {
                                    errors += "ghifBrandArchive contains duplicate normalized ZIP entry paths."
                                }
                                if (entry.method != ZipEntry.STORED &&
                                    entry.method != ZipEntry.DEFLATED
                                ) {
                                    errors += "ghifBrandArchive contains an unsupported compression method."
                                }
                                if (entry.size > 5_000_000L || entry.compressedSize > 5_000_000L) {
                                    errors += "ghifBrandArchive contains an oversized entry."
                                }
                                if (!entry.isDirectory && entry.size >= 0) expandedBytes += entry.size
                                val resourcePrefix = "$archiveResourceDirectory/"
                                if (!entry.isDirectory && normalizedName.startsWith(resourcePrefix)) {
                                    archivedResources[normalizedName.removePrefix(resourcePrefix)] = entry
                                }
                            }
                            if (expandedBytes > 20_000_000L) {
                                errors += "ghifBrandArchive expanded contents exceed 20 MB."
                            }
                            if (resourceDirectory != null && resourceDirectory.isDirectory) {
                                val localResources = resourceDirectory.walkTopDown()
                                    .filter { it.isFile }
                                    .associateBy { it.relativeTo(resourceDirectory).invariantSeparatorsPath }
                                if (archivedResources.keys != localResources.keys) {
                                    errors += "ghifBrandResDir files must exactly match the files under ghifBrandResourceDirectory in the verified ZIP archive."
                                }
                                archivedResources.forEach { (relativePath, entry) ->
                                    val localFile = localResources[relativePath] ?: return@forEach
                                    val localSha256 = MessageDigest.getInstance("SHA-256")
                                        .digest(localFile.readBytes())
                                        .joinToString("") { "%02x".format(it) }
                                    val archivedSha256 = zip.getInputStream(entry).use { input ->
                                        MessageDigest.getInstance("SHA-256")
                                            .digest(input.readBytes())
                                            .joinToString("") { "%02x".format(it) }
                                    }
                                    if (localSha256 != archivedSha256) {
                                        errors += "ghifBrandResDir content differs from the verified ZIP archive."
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (failure: Exception) {
                errors += "ghifBrandArchive must be a readable ZIP archive with safe relative entries."
            }
        }

        val apiBaseUrl = ghifApiBaseUrl?.trim().orEmpty()
        val clientId = ghifClientId?.trim().orEmpty()
        if ((ghifApiBaseUrl != null && apiBaseUrl != ghifApiBaseUrl) ||
            (ghifClientId != null && clientId != ghifClientId)
        ) {
            errors += "Ghif public runtime configuration must not contain surrounding whitespace."
        }
        if (apiBaseUrl.isBlank() != clientId.isBlank()) {
            errors += "ghifApiBaseUrl and ghifClientId must be supplied together or both omitted."
        }
        if (apiBaseUrl.isNotBlank()) {
            val httpsUrlPattern =
                Regex("^https://[A-Za-z0-9](?:[A-Za-z0-9.-]*[A-Za-z0-9])?(?::[0-9]{1,5})?(?:/[^?#]*)?$")
            val localEmulatorHttpPattern = Regex("^http://10\\.0\\.2\\.2:8080(?:/[^?#]*)?$")
            if (!apiBaseUrl.matches(httpsUrlPattern) && !apiBaseUrl.matches(localEmulatorHttpPattern)) {
                errors += "ghifApiBaseUrl must be HTTPS, except for the Android emulator host gateway http://10.0.2.2:8080 in debug builds."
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
        versionCode = providers.gradleProperty("appVersionCode").map(String::toInt).getOrElse(standaloneDebugVersionCode)
        versionName = providers.gradleProperty("appVersion").getOrElse(standaloneDebugVersionName)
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
            versionName = providers.gradleProperty("ghifVersionName").orNull ?: (defaultConfig.versionName ?: "0.1.0-beta.1")
            versionCode = providers.gradleProperty("ghifVersionCode").map(String::toInt).orNull ?: 2
            ghifApplicationId?.trim()?.takeIf(String::isNotBlank)?.let { applicationId = it }
            manifestPlaceholders["appLabel"] = ghifAppName?.trim()?.takeIf(String::isNotBlank) ?: "Ghif"
            manifestPlaceholders["appIcon"] = "@mipmap/ic_launcher"
            ghifBrandPrimary?.trim()?.takeIf(String::isNotBlank)?.let { resValue("color", "brand_primary", it) }
            ghifBrandOnPrimary?.trim()?.takeIf(String::isNotBlank)?.let { resValue("color", "brand_on_primary", it) }
            ghifBrandSecondary?.trim()?.takeIf(String::isNotBlank)?.let { resValue("color", "brand_secondary", it) }
            manifestPlaceholders["ghifApiBaseUrl"] = ghifApiBaseUrl?.trim().orEmpty()
            manifestPlaceholders["ghifClientId"] = ghifClientId?.trim().orEmpty()
            manifestPlaceholders["ghifUsesCleartextTraffic"] = (ghifApiBaseUrl?.trim()?.startsWith("http://") == true).toString()
        }
        create("ghifLocal") {
            dimension = "distribution"
            applicationIdSuffix = ".ghiflocal"
            versionNameSuffix = "-ghif-local"
            manifestPlaceholders["appLabel"] = "Ghif Local"
            manifestPlaceholders["appIcon"] = "@drawable/ic_launcher"
            manifestPlaceholders["ghifApiBaseUrl"] = "http://10.0.2.2:8080"
            manifestPlaceholders["ghifClientId"] = "ghif-android-local"
            manifestPlaceholders["ghifUsesCleartextTraffic"] = "true"
            resValue("color", "brand_primary", "#374151")
            resValue("color", "brand_on_primary", "#FFFFFF")
            resValue("color", "brand_secondary", "#0F766E")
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
        buildConfig = true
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
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "2g"
            it.jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
        }
    }

    // Compile the Ghif host adapter and its contract tests only in the common unit-test
    // source set. This exercises Ghif code without building a Ghif product variant or
    // bypassing owner-supplied brand/archive validation; no Ghif source enters the APK.
    sourceSets {
        getByName("test") {
            // AGP 9 built-in Kotlin reads Kotlin sources from AndroidSourceSet.kotlin.
            kotlin.directories += "src/ghif/java"
            kotlin.directories += "src/testGhif/java"
            resources.srcDir("src/testGhif/resources")
        }
        getByName("ghifLocal") {
            manifest.srcFile("src/ghif/AndroidManifest.xml")
            kotlin.directories += "src/ghif/java"
        }
    }
}

androidComponents.beforeVariants { variantBuilder ->
    if (variantBuilder.name == "ghifLocalRelease") {
        variantBuilder.enable = false
    }
}

// Production Ghif variants require owner-supplied identity and assets.
// Ghif Local is a separate, non-distributable debug flavor with an explicit local API endpoint.
tasks.configureEach {
    if (name.startsWith("preGhif") && !name.startsWith("preGhifLocal")) {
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
    add("standaloneImplementation", project(":callrecorder-sdk-shizuku"))
    add("ghifLocalImplementation", project(":callrecorder-sdk-shizuku"))
    if (ghifShizukuPackaged == "true") {
        add("ghifImplementation", project(":callrecorder-sdk-shizuku"))
    }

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
    // Keep Hilt's metadata reader aligned with the Kotlin compiler (google/dagger#5190).
    ksp(libs.kotlin.metadata.jvm)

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


if (ghifApiBaseUrl?.trim()?.startsWith("http://") == true) {
    tasks.configureEach {
        if (name.contains("release", ignoreCase = true)) {
            doFirst {
                throw GradleException("Local HTTP GHif API endpoints are permitted only for debug builds.")
            }
        }
    }
}
