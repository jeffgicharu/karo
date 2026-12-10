plugins {
    id("karo.java-library")
}

dependencies {
    api(project(":libs:events"))
    api(libs.boot.starter.kafka)
    api(libs.boot.starter.jdbc)
    api(libs.boot.starter.jackson)
    implementation(libs.boot.starter.actuator)
    annotationProcessor(libs.boot.configuration.processor)

    testImplementation(libs.boot.starter.test)
    testImplementation(libs.boot.starter.kafka.test)
    testImplementation(libs.boot.testcontainers)
    testImplementation(libs.testcontainers.junit)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.kafka)
    testImplementation(libs.flyway.postgresql)
    testImplementation(libs.boot.starter.flyway)
    testRuntimeOnly(libs.postgresql)
}
