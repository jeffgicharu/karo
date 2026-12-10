// A deployable Spring Boot service: actuator, Prometheus metrics, build info and a layered jar.
plugins {
    id("karo.java-conventions")
    id("org.springframework.boot")
}

val libs = the<VersionCatalogsExtension>().named("libs")

fun lib(alias: String) = libs.findLibrary(alias).get()

dependencies {
    implementation(lib("boot-starter-actuator"))
    runtimeOnly(lib("micrometer-prometheus"))
    annotationProcessor(lib("boot-configuration-processor"))

    testImplementation(lib("boot-starter-test"))
}

springBoot {
    buildInfo {
        excludes = setOf("time")
    }
}

tasks.named<Jar>("jar") {
    // Only the Boot fat jar is shipped.
    enabled = false
}

tasks.named<org.springframework.boot.gradle.tasks.bundling.BootJar>("bootJar") {
    // A fixed name, so the image build can find it without knowing the version.
    archiveFileName = "${project.name}.jar"
}
