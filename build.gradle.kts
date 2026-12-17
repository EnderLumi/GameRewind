// GameRewind – build script (Minecraft 1.8.9, Ornithe Gen2, OneConfig)
// Setup mirrors OneConfig's own `minecraft/ornithe.gradle.kts` (OneConfig 1.11.x).

plugins {
    id("net.fabricmc.fabric-loom-remap") version "1.19-SNAPSHOT"
    id("ploceus") version "1.17.4"
    kotlin("jvm") version "2.5.0"
    kotlin("plugin.compose") version "2.5.0"
}

val modVersion = property("mod_version").toString()
group = property("maven_group").toString()
version = modVersion
base { archivesName = "GameRewind" }

repositories {
    fun scoped(url: String, vararg groups: String) = maven(url) {
        content { for (g in groups) includeGroupAndSubgroups(g) }
    }
    mavenCentral()
    google()
    maven("https://maven.fabricmc.net/")
    maven("https://maven.ornithemc.net/releases")
    scoped("https://repo.polyfrost.org/releases", "org.polyfrost")
    scoped("https://repo.polyfrost.org/snapshots", "org.polyfrost")
    scoped("https://repo.hypixel.net/repository/Hypixel/", "net.hypixel")       // Hypixel Mod API
    scoped("https://maven.bawnorton.com/releases", "com.github.bawnorton")      // MixinSquared
    scoped("https://redirector.kotlinlang.org/maven/compose-dev", "org.jetbrains")
    scoped("https://api.modrinth.com/maven", "maven.modrinth")
    scoped("https://maven.terraformersmc.com/releases", "com.terraformersmc")
}

ploceus {
    setIntermediaryGeneration(2)
}

// Same exclusions OneConfig uses: Compose UI/Skiko are replaced by PolyCompose,
// LWJGL 2 is replaced by Pylon (LWJGL 3).
// Pylon itself is excluded too: OneClient ships it (pylon-0.3.2 in the mods folder), we don't need it to
// compile, and its only Maven repo (maven.cloverclient.com) timed out on the first build.
configurations.configureEach {
    exclude(group = "pl.tomgirl")
    exclude(group = "org.jetbrains.skiko")
    exclude(group = "org.jetbrains.compose.ui", module = "ui-skiko")
    exclude(group = "org.jetbrains.compose.ui", module = "ui-skiko-desktop")
    exclude(group = "org.jetbrains.compose.ui", module = "ui")
    exclude(group = "org.jetbrains.compose.ui", module = "ui-desktop")
    exclude(group = "org.lwjgl.lwjgl")
}

dependencies {
    minecraft("com.mojang:minecraft:${property("minecraft_version")}")
    mappings("net.ornithemc:feather-gen2:${property("minecraft_version")}+build.${property("feather_build")}:v2")
    modImplementation("net.fabricmc:fabric-loader:${property("loader_version")}")
    ploceus.dependOsl(property("osl_version").toString())

    modImplementation("net.fabricmc:fabric-language-kotlin:${property("fabric_language_kotlin_version")}")

    // OneConfig is installed by OneClient, so we only compile against it (never bundle it).
    // Its POM pulls in all OneConfig modules, PolyCompose, Pylon and the Hypixel Mod API.
    modCompileOnly("org.polyfrost.oneconfig:1.8.9-ornithe:${property("oneconfig_version")}")

    testImplementation(platform("org.junit:junit-bom:${property("junit_version")}"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

kotlin {
    jvmToolchain(25)
    compilerOptions {
        optIn.add("org.polyfrost.oneconfig.api.ui.v1.ExperimentalOneConfigUiApi")
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release = 25
}

tasks.processResources {
    inputs.property("version", modVersion)
    filesMatching("fabric.mod.json") {
        expand("version" to modVersion)
    }
}

tasks.jar {
    from("LICENSE") { rename { "${it}_GameRewind" } }
}

tasks.test {
    useJUnitPlatform()
    maxHeapSize = "1G"
    // Minecraft's log4j config writes logs/latest.log into the working dir - keep that out of the project
    workingDir = layout.buildDirectory.dir("test-run").get().asFile
    doFirst { workingDir.mkdirs() }
    testLogging {
        events("failed")
        showStackTraces = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// Packs everything the mod compiles against (named Minecraft jar, OneConfig, PolyCompose, ...)
// plus the Feather mappings into devrefs/devrefs.zip. The assistant reads this file to look up
// exact class and method names instead of guessing them. It is NOT part of the mod.
tasks.register<Zip>("exportDevRefs") {
    group = "gamerewind"
    description = "Packs the compile classpath and mappings for API lookups."
    archiveFileName = "devrefs.zip"
    destinationDirectory = layout.projectDirectory.dir("devrefs")
    isZip64 = true
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from(sourceSets.main.map { it.compileClasspath }) { into("classpath") }
    from(fileTree(gradle.gradleUserHomeDir.resolve("caches/fabric-loom")) { include("**/*.tiny") }) {
        into("mappings/user-cache")
    }
    from(fileTree(layout.projectDirectory.dir(".gradle/loom-cache")) { include("**/*.tiny") }) {
        into("mappings/project-cache")
    }
}
