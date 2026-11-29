pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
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

rootProject.name = "DeviceHub"

include(":app")
include(":core")
include(":domain")
include(":data")
include(":features:dashboard")
include(":features:devices")
include(":features:remote")
include(":features:diagnostics")
include(":features:automations")
include(":features:settings")
include(":integrations:api")
include(":integrations:desktop")
include(":integrations:androidtv")
include(":integrations:playstation")
include(":companion-server")
