plugins {
    id("karo.java-library")
}

dependencies {
    api(libs.boot.starter.oauth2.resource.server)
    implementation(libs.boot.starter.webmvc)
    annotationProcessor(libs.boot.configuration.processor)

    testImplementation(project(":libs:testing"))
    testImplementation(libs.boot.starter.test)
    testImplementation(libs.boot.starter.webmvc.test)
    testImplementation(libs.boot.starter.security.test)
}
