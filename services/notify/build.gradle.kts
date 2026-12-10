plugins {
    id("karo.spring-service")
}

dependencies {
    implementation(libs.boot.starter.webmvc)
    implementation(libs.boot.starter.validation)

    testImplementation(libs.boot.starter.webmvc.test)
}
