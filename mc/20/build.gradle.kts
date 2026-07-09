import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.moddev.legacy.forge)
    alias(libs.plugins.kotlin.jvm)
}

group = "calebxzau.craftrdi"
version = "6"

base {
    archivesName.set("craftrdi-mc20")
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(21))
    }
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
    withSourcesJar()
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_21)
    }
}

legacyForge {
    version = "${libs.versions.minecraft.get()}-${libs.versions.forge.get()}"

    runs {
        create("client") {
            client()
            programArgument("--width")
            programArgument("2560")
            programArgument("--height")
            programArgument("1440")
            gameDirectory = file("run")
        }
    }

    mods {
        create("craftrdi") {
            sourceSet(sourceSets.main.get())
        }
    }

    parchment {
        minecraftVersion = libs.versions.minecraft.get()
        mappingsVersion = libs.versions.parchment.get()
    }
}

mixin {
    add(sourceSets.main.get(), "craftrdi.mixins.refmap.json")
    config("craftrdi.mixins.json")
}

repositories {
    mavenCentral()
    maven {
        name = "MinecraftForge"
        url = uri("https://maven.minecraftforge.net/")
    }
}

dependencies {
    annotationProcessor("org.spongepowered:mixin:${libs.versions.mixin.get()}:processor")
    runtimeOnly(libs.lwjgl)
    runtimeOnly(libs.lwjgl.opengl)
    //additionalRuntimeClasspath(libs.kotlin.stdlib)
}

val modProperties = mapOf(
    "mod_id" to "craftrdi",
    "mod_name" to "CraftRDI",
    "mod_version" to project.version,
    "minecraft_version" to libs.versions.minecraft.get(),
    "forge_version" to libs.versions.forge.get(),
)

tasks.processResources {
    inputs.properties(modProperties)
    filesMatching("META-INF/mods.toml") {
        expand(modProperties)
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}
