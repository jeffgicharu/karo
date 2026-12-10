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
    // Only for TestTokens; services that use it already depend on the security library themselves.
    compileOnly(project(":libs:service-security"))
}
