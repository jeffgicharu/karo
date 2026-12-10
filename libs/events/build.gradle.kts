plugins {
    id("karo.java-library")
}

dependencies {
    // Event payloads are plain records; only the annotations are needed to describe them.
    api("com.fasterxml.jackson.core:jackson-annotations")

    testImplementation(libs.boot.starter.test)
}
