plugins {
    id("karo.spring-service")
}

dependencies {
    implementation(platform(libs.spring.cloud.bom))
    implementation(libs.spring.cloud.gateway.webmvc)
    implementation(libs.boot.starter.restclient)
    implementation(libs.httpclient5)
    implementation(libs.boot.starter.validation)
    implementation(libs.boot.starter.security)
    implementation(libs.boot.starter.oauth2.authorization.server)
    implementation(project(":libs:service-security"))
    implementation(libs.boot.starter.data.redis)
    implementation(libs.boot.starter.session.data.redis)
    implementation(libs.boot.starter.jdbc)
    implementation(libs.boot.starter.flyway)
    implementation(libs.flyway.postgresql)
    runtimeOnly(libs.postgresql)

    testImplementation(project(":libs:testing"))
    testImplementation(libs.boot.starter.webmvc.test)
    testImplementation(libs.boot.starter.security.test)
}
