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
        // sherpa-onnx (#996) is in no Maven repository: its maker publishes the Android package as a file of the
        // GitHub release. Only this group comes from there, and it comes from nowhere else.
        exclusiveContent {
            forRepository {
                ivy("https://github.com/k2-fsa/sherpa-onnx/releases/download") {
                    name = "sherpa-onnx releases"
                    patternLayout { artifact("v[revision]/[artifact]-[revision].[ext]") }
                    metadataSources { artifact() }
                }
            }
            filter { includeGroup("com.k2fsa.sherpa.onnx") }
        }
    }
}

rootProject.name = "SmartAIKeyboard"
include(":app")
