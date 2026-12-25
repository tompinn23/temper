plugins {
    `java-gradle-plugin`
}

repositories {
    maven("https://maven.yonside.org/releases") {
        name = "yonside"
    }
    maven("https://maven.yonside.org/snapshots") {
        name = "yonside-snapshots"
    }
    mavenCentral()
    mavenLocal()
}

dependencies {
    // Also puts the org.yonside.bellows plugin on every project's build classpath, so this is where its version is set;
    // the projects apply it without one.
    implementation("org.yonside.bellows:gradle-plugin:1.11-SNAPSHOT")

    implementation("org.ow2.asm:asm:9.10.1")
    implementation("org.ow2.asm:asm-tree:9.10.1")
}

tasks.compileJava {
    options.release = 17
}

gradlePlugin {
    plugins {
        create("patches") {
            id = "org.yonside.billet.patches"
            implementationClass = "org.yonside.billet.patches.PatchesPlugin"
        }
    }
}
