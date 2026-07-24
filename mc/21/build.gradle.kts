import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.moddev)
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

group = "calebxzau.craftrdi"
version = "6"

base {
    archivesName.set("craftrdi-mc21")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
    sourceCompatibility = JavaVersion.VERSION_25
    targetCompatibility = JavaVersion.VERSION_25
    withSourcesJar()
}

kotlin {
    jvmToolchain(25)
    sourceSets {
        val main by getting {
            kotlin.srcDir("../../shared/game-bridge/src/main/kotlin")
        }
    }
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_25)
    }
}

neoForge {
    version = libs.versions.neoforge.get()

    parchment {
        minecraftVersion = libs.versions.minecraft.get()
        mappingsVersion = libs.versions.parchment.get()
    }

    runs {
        create("client") {
            client()
            programArgument("--width")
            programArgument("2560")
            programArgument("--height")
            programArgument("1440")
            systemProperty("mixin.hotSwap", "true")
            systemProperty("craftrdi.debug", "true")
            systemProperty("craftrdi.modpack.id", "true")
            gameDirectory = file("run")
        }
    }

    mods {
        create("craftrdi") {
            sourceSet(sourceSets.main.get())
        }
    }
}

dependencies {
    implementation(kotlin("stdlib"))
    add("additionalRuntimeClasspath", kotlin("stdlib"))
    implementation(libs.kotlinx.serialization.json)
    add("additionalRuntimeClasspath", libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    add("additionalRuntimeClasspath", libs.kotlinx.coroutines.core)
    implementation(libs.okhttp)
    add("additionalRuntimeClasspath", libs.okhttp)
}

val modProperties = mapOf(
    "mod_id" to "craftrdi",
    "mod_name" to "CraftRDI",
    "mod_version" to project.version,
    "minecraft_version_range" to "[1.21.1,1.21.2)",
    "neoforge_version_range" to "[21.1.233,)",
    "loader_version_range" to "[4,)",
    "kotlin_for_forge_version_range" to "[5.12.0,)",
)

tasks.processResources {
    inputs.properties(modProperties)
    from("../../client/assets/image/src/main/resources/assets/images/bg.jpg") {
        into("assets/craftrdi/images")
    }
    filesMatching("META-INF/neoforge.mods.toml") {
        expand(modProperties)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}
