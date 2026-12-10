plugins {
    id("karo.spring-service")
}

dependencies {
    implementation(project(":libs:messaging"))
    implementation(libs.boot.starter.webmvc)
    implementation(libs.boot.starter.validation)
    implementation(libs.boot.starter.flyway)
    implementation(libs.flyway.postgresql)
    runtimeOnly(libs.postgresql)

    testImplementation(project(":libs:testing"))
    testImplementation(libs.boot.starter.webmvc.test)
}
