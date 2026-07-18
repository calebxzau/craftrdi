plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    implementation(libs.minecraft.auth)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlin.logging)
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
    testRuntimeOnly(libs.logback.classic)
}
