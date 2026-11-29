// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 SlimeFunToJEI contributors
plugins {
    java
}

group = "io.github.slimefuntojei"

// Lowest server API the jar loads on. Compiling against it keeps newer API out by accident; everything newer
// (and every server internal) is reached by reflection and feature detection at runtime.
// CI compiles against newer APIs too: -PpaperApi=1.21.11-R0.1-SNAPSHOT, -PpaperApi=26.3.build.265-stable -PapiJvm=25.
val paperApi = providers.gradleProperty("paperApi").getOrElse("1.20.6-R0.1-SNAPSHOT")
// Optional folder with reference jars for the static compatibility tests (Slimefun class-file signature checks).
// Tests that need it are skipped when it is not set. Nothing from that folder is ever executed or packaged.
val compatDir = providers.gradleProperty("compatDir").getOrElse("")

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/") {
        content {
            includeGroupAndSubgroups("io.papermc")
            includeGroup("net.md-5")
            includeGroup("com.mojang")
        }
    }
    maven("https://repo.viaversion.com") {
        content { includeGroup("com.viaversion") }
    }
}

dependencies {
    // Everything is provided by the server at runtime; nothing is shaded into the jar.
    compileOnly("io.papermc.paper:paper-api:$paperApi")
    compileOnly("com.viaversion:viaversion-api:5.12.3")     // only used from io.github.slimefuntojei.ids.via
    compileOnly("io.netty:netty-transport:4.1.97.Final")    // = Paper 1.20.6; the handler API is the same on 4.2.x

    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
    testImplementation("io.papermc.paper:paper-api:$paperApi")
    testImplementation("com.viaversion:viaversion-api:5.12.3")
    testImplementation("io.netty:netty-transport:4.1.97.Final")
    testImplementation("org.ow2.asm:asm:9.11.1")              // reads reference class files without loading them
}

java {
    withSourcesJar()
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = 21                 // Paper 1.20.6-1.21.11 run Java 21; 26.x runs Java 25 (also loads Java 21 classes)
    options.compilerArgs.addAll(listOf("-Xlint:all,-processing,-classfile,-serial", "-parameters"))
}

// plugin.yml "website" (shown by /version and plugin lists): -Pwebsite=<url>, else the GitHub repository a CI build runs
// in (GITHUB_REPOSITORY), else the line is left out.
val website = providers.gradleProperty("website")
    .orElse(providers.environmentVariable("GITHUB_REPOSITORY").map { "https://github.com/$it" })
    .getOrElse("")

tasks.processResources {
    val props = mapOf("version" to project.version.toString(), "website" to website)
    val noWebsite = website.isBlank()
    inputs.properties(props)
    filteringCharset = "UTF-8"
    filesMatching("plugin.yml") {
        expand(props)
        filter { line: String -> if (noWebsite && line.startsWith("website:")) null else line }
    }
}

tasks.jar {
    archiveFileName = "SlimeFunToJEI-${project.version}.jar"
    manifest {
        attributes(
            // Paper 1.20.5-1.21.11: skip the Spigot->Mojang plugin remapping pass (internals are only reached by
            // reflection, with Mojang names).
            "paperweight-mappings-namespace" to "mojang",
            "Implementation-Title" to "SlimeFunToJEI",
            "Implementation-Version" to project.version.toString(),
        )
    }
    from(files("LICENSE", "NOTICE")) { into("META-INF") }
}

tasks.named<Jar>("sourcesJar") {
    from(files("LICENSE", "NOTICE")) { into("META-INF") }
}

tasks.test {
    useJUnitPlatform()
    systemProperty("slimefuntojei.compatDir", compatDir)
}

// CI "API drift" job only: compile against a Java-25 API (26.x) while still emitting Java 21 class files.
if (providers.gradleProperty("apiJvm").isPresent) {
    val apiJvm = providers.gradleProperty("apiJvm").get().toInt()
    listOf("compileClasspath", "testCompileClasspath", "testRuntimeClasspath").forEach { name ->
        configurations.named(name) {
            attributes { attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, apiJvm) }
        }
    }
}
