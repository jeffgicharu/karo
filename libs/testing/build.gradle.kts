plugins {
    id("karo.java-library")
}

dependencies {
    api(libs.boot.testcontainers)
    api(libs.testcontainers.junit)
    api(libs.testcontainers.postgresql)
    api(libs.testcontainers.kafka)
    api(libs.boot.starter.test)
    api(libs.awaitility)
    implementation(libs.boot.starter.kafka)
    api(project(":libs:service-security"))
}
