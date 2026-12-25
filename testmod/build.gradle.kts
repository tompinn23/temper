buildscript {
    dependencies {
        // Not used by this script. Gradle builds what is on its classpath before configuring the project, which is
        // when Bellows reads these jars.
        classpath("org.yonside:billet:1.0-SNAPSHOT") { isTransitive = false }
        classpath("org.yonside:billet-patches:1.21.1-1.0-SNAPSHOT:patches") { isTransitive = false }
    }
}

plugins {
    java
    // Keep in step with the version in ../buildSrc/build.gradle.kts.
    id("org.yonside.bellows") version "1.11-SNAPSHOT"
}

repositories {
    mavenCentral()
}

bellows {
    version = "1.21.1"
    billet {
        // Resolves to the source in ../../billet, whatever its version.
        version = "1.0-SNAPSHOT"
    }
}
