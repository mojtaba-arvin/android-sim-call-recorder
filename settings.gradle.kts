pluginManagement {
    repositories {
        // Resolve Kotlin's Gradle plugin marker and implementation from the
        // Maven Central mirror before falling back to the public plugin portal.
        // This avoids intermittent plugin-portal metadata failures on cold runners.
        maven {
            name = "KotlinPluginMavenCentralMirror"
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
            content {
                includeGroup("org.jetbrains.kotlin.plugin.compose")
                includeGroupByRegex("org\\.jetbrains\\.kotlin(\\..*)?")
            }
        }
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        // Resolve all Maven Central artifacts through Google's hosted mirror first.
        // Cold hosted runners have intermittently failed to retrieve transitive compiler,
        // KSP, Kotlin and test dependencies from repo.maven.apache.org. Keep Maven Central
        // as the explicit fallback; do not make builds depend on a warm Gradle cache.
        maven {
            name = "ReliabilityMavenCentralMirror"
            url = uri("https://maven-central.storage-download.googleapis.com/maven2/")
        }
        mavenCentral()
    }
}

rootProject.name = "sim-call-recorder"
include(":app", ":callrecorder-sdk", ":callrecorder-sdk-shizuku", ":sdk-consumer-smoke", ":sdk-consumer-smoke-shizuku")
