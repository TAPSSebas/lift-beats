pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "LiftBeats"
include(":app", ":voice", ":link:session", ":link:jam", ":core:design")
include(":music:library", ":music:player")
include(":workout:log", ":feature:workout")
include(":feature:music", ":feature:connect", ":feature:settings")
