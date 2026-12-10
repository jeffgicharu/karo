plugins {
    id("karo.spring-service")
}

dependencies {
    implementation(platform(libs.spring.cloud.bom))
    implementation(libs.spring.cloud.gateway.webmvc)
    implementation(libs.boot.starter.restclient)

    testImplementation(libs.boot.starter.webmvc.test)
}
