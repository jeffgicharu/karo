plugins {
    id("karo.spring-service")
}

dependencies {
    implementation(project(":libs:service-security"))
    implementation(libs.boot.starter.webmvc)
    implementation(libs.boot.starter.validation)
    implementation(libs.boot.starter.restclient)

    testImplementation(project(":libs:testing"))
    testImplementation(libs.boot.starter.webmvc.test)
    testImplementation(libs.boot.starter.security.test)
}
