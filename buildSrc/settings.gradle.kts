// The repositories of the build logic, which does not see those of ../settings.gradle.kts. The mirror is
// needed here too (see there): Gradle's plugin portal sends requests for other libraries on to Maven Central.
pluginManagement {
    repositories {
        System.getenv("MAVEN_CENTRAL_MIRROR")?.let { maven(it) { name = "Mirror of Maven Central" } }
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositories {
        System.getenv("MAVEN_CENTRAL_MIRROR")?.let { maven(it) { name = "Mirror of Maven Central" } }
        mavenCentral()
    }
}
