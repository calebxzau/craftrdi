import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    application
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ktor)
    idea
}

allprojects {
    group = "calebxzau.craftrdi"
    version = "0.1.0"

    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        extensions.configure<KotlinJvmProjectExtension> {
            jvmToolchain(25)
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_25)
            }
        }
    }

    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release.set(25)
    }
}

project(":shared:model") {
    layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("shared/model"))
}

dependencies {
    implementation(project(":shared:model"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.bundles.ktor.server)
    implementation(libs.koin.core)
    implementation(libs.koin.ktor)
    implementation(libs.koin.logger.slf4j)
    implementation(libs.exposed.core)
    implementation(libs.exposed.jdbc)
    implementation(libs.hikari)
    implementation(libs.flyway.core)
    implementation(libs.flyway.postgresql)
    implementation(libs.postgresql)
    implementation(libs.kotlin.logging)
    implementation(libs.logback.classic)
    implementation(libs.tomlkt)
    implementation(libs.zstd.jni)
    testImplementation(kotlin("test-junit5"))
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.junit.jupiter)
    testRuntimeOnly(libs.junit.jupiter.engine)
}

application {
    mainClass.set("calebxzau.craftrdi.server.master.ApplicationKt")
}

ktor {
    fatJar {
        archiveFileName.set("master.jar")
    }
}

idea {
    module {
        excludeDirs.add(layout.projectDirectory.dir("run").asFile)
    }
}

val runDir = layout.projectDirectory.dir("run").asFile

tasks.withType<JavaExec>().configureEach {
    workingDir = runDir
    doFirst {
        runDir.mkdirs()
    }
}

tasks.test {
    useJUnitPlatform()
}
