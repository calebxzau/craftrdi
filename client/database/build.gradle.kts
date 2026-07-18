plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.sqldelight)
}

dependencies {
    implementation(project(":game"))
    implementation(project(":shared:model"))
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.sqldelight.coroutines.extensions)
    implementation(libs.sqldelight.sqlite.driver) {
        exclude(group = "org.xerial", module = "sqlite-jdbc")
    }
    implementation("org.xerial:sqlite-jdbc:${libs.versions.sqlite.get()}:without-natives")
    runtimeOnly("org.xerial:sqlite-jdbc:${libs.versions.sqlite.get()}:natives-windows")
    testImplementation(kotlin("test"))
    testImplementation(libs.kotlinx.coroutines.test)
}

sqldelight {
    databases {
        register("CraftRdiDatabase") {
            packageName.set("calebxzau.craftrdi.client.database")
        }
    }
}
