pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google(); mavenCentral()
    }
}
rootProject.name = "MiParallel"
include(":app", ":data", ":bcore", ":black-reflection", ":black-compiler", ":testapp", ":testsplit")
