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
    }
}
rootProject.name = "harness-control"
include(":app")
if (providers.gradleProperty("hcMacro").isPresent) include(":macrobenchmark") // 0.9.5: measuring module, only on request (-PhcMacro=true); not part of the normal build
