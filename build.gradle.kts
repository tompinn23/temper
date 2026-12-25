import org.yonside.billet.patches.RemapToIntermediaryTask

plugins {
    `java-library`
    `maven-publish`
    id("org.yonside.bellows")
    id("org.yonside.billet.patches")
    id("com.palantir.git-version") version "5.2.0"
}

group = "org.yonside"

val minecraftVersion = "1.21.1"
version = "0.10.1+$minecraftVersion"



repositories {
    mavenCentral()
}

bellows {
    version = minecraftVersion
}

minecraftPatches {
    minecraft = minecraftVersion
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(21)
}

val api: SourceSet = sourceSets.api.get()

// The API may use Minecraft, but only as Mojang ships it: it is compiled before the patches, which call it.
configurations.apiCompileClasspath { extendsFrom(configurations.minecraft.get()) }

dependencies {
    // What the patched sources call.
    compileOnly(api.output)
    patchClasspath(api.output)

    // Billet ships ASM itself.
    apiCompileOnly("org.ow2.asm:asm:9.11.1")
}

tasks.compileJava { enabled = false }
tasks.jar { enabled = false }

// In the readable names, for development.
val apiJar = tasks.register<Jar>("apiJar") {
    archiveBaseName = "billet-api-dev"
    from(api.output)
}

// In intermediary, like the patched game it runs with. This is the one that is published.
val remapApi = tasks.register<RemapToIntermediaryTask>("remapApi") {
    description = "Remaps the API to intermediary."
    namedJar = apiJar.flatMap { it.archiveFile }
    intermediaryJar = layout.buildDirectory.file("libs/billet-api-$version.jar")
}

// The binpatch packs Billet applies at launch, with the source patches they were made from.
val patchesJar = tasks.register<Jar>("patchesJar") {
    archiveBaseName = "temper"
    from(listOf("genBinpatchesClient", "genBinpatchesServer").map { project.tasks.named(it) })
    from(minecraftPatches.patches) { into("patches") }
}
tasks.assemble { dependsOn(remapApi, patchesJar) }

// The jar task makes nothing here, so other builds, such as the test mod's, get these two jars instead. They pick one by
// name and classifier, which are the ones Bellows asks for, not the published ones: it doesn't know temper and billet-api yet. They
// are builds for development, so their API is the one in the readable names.
listOf(configurations.apiElements, configurations.runtimeElements).forEach { elements ->
    elements {
        outgoing.artifacts.clear()
        outgoing.artifact(apiJar) {
            name = "billet-patches"
            classifier = "api"
        }
        outgoing.artifact(patchesJar) {
            name = "billet-patches"
            classifier = "patches"
        }
    }
}

publishing {
    publications {
        create<MavenPublication>("api") {
            artifactId = "billet-api"
            artifact(remapApi.flatMap { it.intermediaryJar }) {
                // Otherwise guessed from the file name, whose version has dots.
                classifier = null
                extension = "jar"
            }
        }
        create<MavenPublication>("patches") {
            artifactId = "temper"
            artifact(patchesJar)
        }
    }
    repositories {
        // Credentials come from yonsideUsername / yonsidePassword in gradle.properties.
        maven {
            name = "yonside"
            val kind = if (version.toString().endsWith("-SNAPSHOT")) "snapshots" else "releases"
            url = uri("https://maven.yonside.org/$kind")
            credentials(PasswordCredentials::class)
        }
    }
}
