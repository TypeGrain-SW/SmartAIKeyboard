// MAVEN_CENTRAL_MIRROR: only CI sets it (.github/actions/gradle, #865), to a copy of Maven Central that is
// asked first. Whatever it does not have comes from Maven Central, as everything does without it.
pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        System.getenv("MAVEN_CENTRAL_MIRROR")?.let { maven(it) { name = "Mirror of Maven Central" } }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        System.getenv("MAVEN_CENTRAL_MIRROR")?.let { maven(it) { name = "Mirror of Maven Central" } }
        mavenCentral()
    }
}

rootProject.name = "SmartAIKeyboard"
include(":app")
