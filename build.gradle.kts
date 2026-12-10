// Static analysis on SonarCloud. CI runs `./gradlew sonar` on main once the SONAR_TOKEN secret exists; each
// module's tests and JaCoCo coverage come from the same build.
plugins {
    id("org.sonarqube") version "7.6.0.18749"
}

sonar {
    properties {
        property("sonar.projectKey", "jeffgicharu_karo")
        property("sonar.organization", "jeffgicharu")
        property("sonar.host.url", "https://sonarcloud.io")
        property("sonar.projectName", "Karo")
    }
}
