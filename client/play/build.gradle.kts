plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    implementation(project(":database"))
    implementation(project(":download"))
    implementation(project(":modpack"))
    implementation(project(":game"))
    implementation(project(":game-bridge"))
    implementation(project(":task"))
    implementation(project(":shared:model"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.ktor.client.mock)
}
