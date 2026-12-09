// Eigenständiger Gradle-Build für die Website (unabhängig vom Android-Build).
// Bauen: ../gradlew -p web installDist   ·   Testen: ../gradlew -p web test
pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}
rootProject.name = "offene-bestellungen-web"
