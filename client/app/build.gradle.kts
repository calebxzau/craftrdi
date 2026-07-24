plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
    idea
}

dependencies {
    implementation(project(":auth"))
    implementation(project(":database"))
    implementation(project(":download"))
    implementation(project(":game"))
    implementation(project(":game-bridge"))
    implementation(project(":shared:game-bridge"))
    implementation(project(":hwspec"))
    implementation(project(":mod-catalog"))
    implementation(project(":modpack"))
    implementation(project(":play"))
    implementation(project(":server-api"))
    implementation(project(":shared:model"))
    implementation(project(":task"))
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
    implementation(libs.lwjgl)
    implementation(libs.lwjgl.glfw)
    implementation(libs.lwjgl.opengl)
    implementation(libs.joml)
    runtimeOnly(project(":assets:font"))
    runtimeOnly(project(":assets:image"))
    runtimeOnly(libs.logback.classic)
    runtimeOnly("org.lwjgl:lwjgl:${libs.versions.lwjgl.get()}:natives-windows")
    runtimeOnly("org.lwjgl:lwjgl-glfw:${libs.versions.lwjgl.get()}:natives-windows")
    runtimeOnly("org.lwjgl:lwjgl-opengl:${libs.versions.lwjgl.get()}:natives-windows")
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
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
