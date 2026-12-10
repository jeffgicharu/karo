// Generates JAXB classes from the XML schemas in src/main/resources/xsd, for SOAP services and clients.
plugins {
    id("com.github.bjornvester.xjc")
}

xjc {
    xsdDir = layout.projectDirectory.dir("src/main/resources/xsd")
}
