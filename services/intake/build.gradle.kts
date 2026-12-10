plugins {
    id("karo.spring-service")
    id("karo.jaxb")
}

dependencies {
    implementation(project(":libs:messaging"))
    implementation(libs.boot.starter.webmvc)
    implementation(libs.boot.starter.validation)
    implementation(libs.commons.csv)
    implementation(project(":libs:service-security"))
    implementation(libs.boot.starter.restclient)
    implementation(libs.spring.ws.core)
    implementation(libs.spring.oxm)
    runtimeOnly(libs.jaxb.runtime)
    implementation(libs.boot.starter.flyway)
    implementation(libs.flyway.postgresql)
    runtimeOnly(libs.postgresql)

    testImplementation(project(":libs:testing"))
    testImplementation(libs.boot.starter.webmvc.test)
}

xjc {
    defaultPackage = "com.jeffgicharu.karo.intake.adapter.in.bankfeed.soap"
}
