// Shared Java settings for every module: toolchain, compiler flags, formatting, tests and coverage.
plugins {
    java
    jacoco
    id("com.diffplug.spotless")
}

val libs = the<VersionCatalogsExtension>().named("libs")

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(libs.findVersion("java").get().requiredVersion)
    }
}

val mockitoAgent = configurations.create("mockitoAgent")

dependencies {
    val bom = platform(libs.findLibrary("spring-boot-bom").get())
    implementation(bom)
    annotationProcessor(bom)
    testImplementation(bom)
    mockitoAgent(bom)
    mockitoAgent(libs.findLibrary("mockito-core").get()) { isTransitive = false }
    testRuntimeOnly(libs.findLibrary("junit-platform-launcher").get())
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = libs.findVersion("java").get().requiredVersion.toInt()
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all,-processing,-serial,-this-escape"))
}

abstract class JavaAgentArguments : CommandLineArgumentProvider {
    @get:Classpath
    abstract val agent: ConfigurableFileCollection

    override fun asArguments() = listOf("-javaagent:${agent.singleFile.absolutePath}")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // Load Mockito as an agent up front; dynamic self-attach is deprecated on JDK 21+.
    jvmArgumentProviders.add(objects.newInstance<JavaAgentArguments>().apply { agent.from(mockitoAgent) })
    maxHeapSize = "512m"
    testLogging {
        events("failed", "skipped")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Coverage as XML for SonarCloud, written by every build after the tests run.
tasks.named<JacocoReport>("jacocoTestReport") {
    dependsOn(tasks.named("test"))
    reports {
        xml.required = true
        html.required = false
    }
}

tasks.named("check") {
    dependsOn(tasks.named("jacocoTestReport"))
}

spotless {
    java {
        // Hand-written code only; generated sources (JAXB classes) live under build/.
        target("src/**/*.java")
        palantirJavaFormat(libs.findVersion("palantir-java-format").get().requiredVersion)
        removeUnusedImports()
        formatAnnotations()
        trimTrailingWhitespace()
        endWithNewline()
    }
}
