plugins {
    id("karo.spring-service")
    id("karo.jaxb")
}

dependencies {
    implementation(libs.boot.starter.webservices)
    implementation(libs.boot.starter.webmvc)
    implementation(libs.boot.starter.validation)
    implementation(libs.wsdl4j)
    implementation(libs.boot.starter.restclient)
    implementation(project(":libs:demo-school"))

    testImplementation(libs.boot.starter.webmvc.test)
}

xjc {
    defaultPackage = "com.jeffgicharu.karo.simulators.bank.soap"
}
