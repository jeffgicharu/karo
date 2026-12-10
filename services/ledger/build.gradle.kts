plugins {
    id("karo.spring-service")
}

dependencies {
    implementation(project(":libs:messaging"))
    implementation(project(":libs:service-security"))
    implementation(libs.boot.starter.webmvc)
    implementation(libs.boot.starter.validation)
    implementation(libs.boot.starter.data.jpa)
    implementation(libs.boot.starter.flyway)
    implementation(libs.flyway.postgresql)
    implementation(libs.springdoc.webmvc.api)
    implementation(libs.commons.csv)
    implementation(libs.anthropic)
    runtimeOnly(libs.postgresql)

    testImplementation(project(":libs:testing"))
    testImplementation(libs.boot.starter.webmvc.test)
    testImplementation(libs.boot.starter.security.test)
}
