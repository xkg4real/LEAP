pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "LEAP"

include(":shared")
include(":assistantUi")
include(":aiGate")
include(":androidApp")
