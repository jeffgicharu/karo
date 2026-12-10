plugins {
    id("karo.spring-service")
}

dependencies {
    implementation(platform(libs.spring.cloud.bom))
    implementation(libs.spring.cloud.gateway.webmvc)

    testImplementation(libs.boot.starter.webmvc.test)
}
