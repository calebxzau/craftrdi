pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "craftrdi-client"

include(
    ":app",
    ":assets:font",
    ":assets:image",
    ":auth",
    ":database",
    ":play",
    ":mod-catalog",
    ":modpack",
    ":game",
    ":hwspec",
    ":download",
    ":task",
    ":server-api",
    ":shared:model",
    ":shared:game-bridge",
    ":game-bridge"
)

project(":shared").projectDir = file("../shared")
project(":shared:model").projectDir = file("../shared/model")
project(":shared:game-bridge").projectDir = file("../shared/game-bridge")
