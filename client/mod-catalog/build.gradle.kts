import org.gradle.api.tasks.testing.Test

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.sqldelight)
}

val modBriefToolRuntime by configurations.creating

dependencies {
    implementation(project(":download"))
    implementation(project(":shared:model"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.json)
    implementation(libs.jsoup)
    implementation(libs.jspecify)
    implementation(libs.kotlin.logging)
    implementation(libs.sqldelight.sqlite.driver) {
        exclude(group = "org.xerial", module = "sqlite-jdbc")
    }
    implementation("org.xerial:sqlite-jdbc:${libs.versions.sqlite.get()}:without-natives")
    runtimeOnly("org.xerial:sqlite-jdbc:${libs.versions.sqlite.get()}:natives-windows")
    compileOnly(libs.pinyin.pro)
    modBriefToolRuntime(libs.pinyin.pro)
    runtimeOnly(libs.logback.classic)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
}

sqldelight {
    databases {
        register("ModBriefDatabase") {
            packageName.set("calebxzau.craftrdi.client.modcatalog.brief.database")
        }
    }
}

val runDir = layout.projectDirectory.dir("run")

tasks.withType<JavaExec>().configureEach {
    workingDir = runDir.asFile
    doFirst {
        runDir.asFile.mkdirs()
    }
}

tasks.withType<Test>().configureEach {
    workingDir = runDir.asFile
    doFirst {
        runDir.asFile.mkdirs()
    }
}

val mainRuntimeClasspath = sourceSets.main.get().runtimeClasspath

tasks.register<JavaExec>("mergeModBrief") {
    group = "mod catalog"
    description = "Merge local PCL and MC百科 data into run/mod_brief.json"
    classpath = mainRuntimeClasspath
    mainClass.set("calebxzau.craftrdi.client.modcatalog.brief.ModBriefMergeMainKt")
}

tasks.register<JavaExec>("fetchMcmodBrief") {
    group = "mod catalog"
    description = "Fetch MC百科 brief data into run/mcmod-data"
    classpath = mainRuntimeClasspath
    mainClass.set("calebxzau.craftrdi.client.modcatalog.brief.McmodBriefFetchMainKt")
}

tasks.register<JavaExec>("convertModBriefToSqlite") {
    group = "mod catalog"
    description = "Convert run/mod_brief.json into run/mod_brief.db"
    classpath = mainRuntimeClasspath + modBriefToolRuntime
    mainClass.set("calebxzau.craftrdi.client.modcatalog.brief.database.ModBriefSqliteMainKt")
}
