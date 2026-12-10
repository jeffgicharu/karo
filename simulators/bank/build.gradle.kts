plugins {
    id("karo.spring-service")
    id("karo.jaxb")
}

dependencies {
    implementation(libs.boot.starter.webservices)
    implementation(libs.boot.starter.webmvc)
    implementation(libs.boot.starter.validation)
    implementation(libs.wsdl4j)

    testImplementation(libs.boot.starter.webmvc.test)
}

xjc {
    defaultPackage = "com.jeffgicharu.karo.simulators.bank.soap"
}
