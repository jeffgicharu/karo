plugins {
    id("karo.spring-service")
}

dependencies {
    implementation(project(":libs:messaging"))
    implementation(project(":libs:service-security"))
    implementation(libs.boot.starter.webmvc)
    implementation(libs.boot.starter.validation)
    implementation(libs.boot.starter.data.jpa)
    implementation(libs.boot.starter.flyway)
    implementation(libs.flyway.postgresql)
    implementation(libs.springdoc.webmvc.api)
    implementation(libs.commons.csv)
    implementation(libs.anthropic)
    implementation(libs.pdfbox)
    implementation(libs.fastexcel)
    implementation(libs.boot.starter.graphql)
    implementation(project(":libs:demo-school"))
    runtimeOnly(libs.postgresql)

    testImplementation(project(":libs:testing"))
    testImplementation(libs.boot.starter.webmvc.test)
    testImplementation(libs.boot.starter.security.test)
}

tasks.named<Test>("test") {
    useJUnitPlatform {
        excludeTags("ai-eval")
    }
}

// Measures the AI matching assistant against the real Claude API. Costs money: run deliberately.
val aiEval by tasks.registering(Test::class) {
    description = "Runs the AI matching evaluation against the Claude API (needs KARO_ANTHROPIC_KEY)."
    group = "verification"
    testClassesDirs = sourceSets["test"].output.classesDirs
    classpath = sourceSets["test"].runtimeClasspath
    useJUnitPlatform {
        includeTags("ai-eval")
    }
    outputs.upToDateWhen { false }
    testLogging.showStandardStreams = true
}
