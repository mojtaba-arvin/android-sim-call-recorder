plugins {
    id("org.jetbrains.kotlinx.binary-compatibility-validator") version "0.18.2"
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt.android) apply false
}

apiValidation {
    // The sample app and the consumer fixture are integration clients, not published library APIs.
    ignoredProjects.addAll(listOf("app", "sdk-consumer-smoke"))
    // Keep implementation packages out of the public binary contract.
    publicPackages.addAll(
        listOf(
            "com.mojtaba.simcallrecorder.sdk",
            "com.mojtaba.simcallrecorder.domain.model",
        ),
    )
}
