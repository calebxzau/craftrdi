import org.gradle.api.internal.artifacts.dsl.dependencies.DependenciesExtensionModule.module

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
    idea
}

dependencies {
    implementation(project(":play"))
    implementation(project(":shared:model"))
    implementation(compose.desktop.currentOs)
    implementation(libs.compose.material3)
    implementation(libs.navigation.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.koin.core)
    implementation(libs.koin.compose)
    implementation(libs.koin.compose.viewmodel)
    implementation(libs.kotlin.logging)
    implementation(libs.tomlkt)
    runtimeOnly(project(":assets:font"))
    runtimeOnly(project(":assets:image"))
    runtimeOnly(libs.logback.classic)
}

compose.desktop {
    application {
        mainClass = "calebxzau.craftrdi.client.MainKt"
    }
}

idea {
    module {
        excludeDirs.add(layout.projectDirectory.dir("run").asFile)
    }
}

val runDir = layout.projectDirectory.dir("run")

tasks.withType<JavaExec>().configureEach {
    workingDir = runDir.asFile
    doFirst {
        workingDir.mkdirs()
    }
}

/*tasks.matching { it.name == "hotRun" || it.name == "hotDev" }.configureEach {
    notCompatibleWithConfigurationCache("Compose Hot Reload run tasks keep runtime state that is not configuration-cache compatible")
}*/
