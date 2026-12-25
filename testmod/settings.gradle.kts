// A build of its own, not a project of Temper's: Bellows needs Billet's jars while Gradle configures, which is before
// a build can make its own. An included build's can be made by then; build.gradle.kts has them built.
pluginManagement {
    repositories {
        maven("https://maven.yonside.org/releases") {
            name = "yonside"
        }
        maven("https://maven.yonside.org/snapshots") {
            name = "yonside-snapshots"
        }
        mavenCentral()
        mavenLocal()
        gradlePluginPortal()
    }
}

rootProject.name = "testmod"

includeBuild("..") {
    dependencySubstitution {
        // The name Bellows asks for Temper by.
        substitute(module("org.yonside:billet-patches")).using(project(":"))
    }
}

// Billet's own repository, checked out beside this one. Without it, Billet comes from Maven.
val billet = file("../../billet")
if (billet.isDirectory) {
    includeBuild(billet) {
        dependencySubstitution {
            substitute(module("org.yonside:billet")).using(project(":"))
        }
    }
}
