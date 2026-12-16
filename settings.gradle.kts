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
        val localMaven = java.io.File("/home/hatch/workspace/.local-maven")
        if (localMaven.isDirectory) maven { url = uri(localMaven) }
        google()
        mavenCentral()
    }
}
rootProject.name = "MolaGalery"
include(":app")
