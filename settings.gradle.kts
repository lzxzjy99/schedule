pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // Optional local copy of the unmodified, official pinned Mozilla artifact.
        maven { url = uri(".local-research/mozilla-maven"); content { includeGroup("org.mozilla.geckoview") } }
        maven { url = uri("https://maven.mozilla.org/maven2/"); content { includeGroup("org.mozilla.geckoview") } }
    }
}

rootProject.name = "LightTimetable"
include(":core", ":app", ":school-browser", ":tju-app")
