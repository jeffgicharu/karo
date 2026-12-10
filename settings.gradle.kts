rootProject.name = "karo"

pluginManagement {
    includeBuild("build-logic")
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins {
    // Lets Gradle download a matching JDK when the machine does not have Java 21.
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        mavenCentral()
    }
}

include(
    "libs:demo-school",
    "libs:events",
    "libs:messaging",
    "libs:service-security",
    "libs:testing",
    "services:gateway",
    "services:intake",
    "services:ledger",
    "services:notify",
    "simulators:bank",
)
