pluginManagement {
    // Plugins resolve only from Google Maven and Maven Central (no Gradle Plugin Portal),
    // because the build sandbox cannot reach the portal.
    repositories {
        google()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "ShotPin"
include(":app")
