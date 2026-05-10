plugins {
    java
}

val javaVersion = rootProject.extra["javaLanguageVersion"] as Int
val paperApiDependency = rootProject.extra["paperApiDependency"] as String
val nmsProjectPath = rootProject.extra["nmsProjectPath"] as String

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(javaVersion))
    sourceCompatibility = JavaVersion.toVersion(javaVersion)
    targetCompatibility = JavaVersion.toVersion(javaVersion)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(javaVersion)
    options.compilerArgs.add("-Xlint:deprecation")
}

sourceSets {
    named("main") {
        java.srcDir("../src/main/java")
        resources.srcDir("../src/main/resources")
    }
}

dependencies {
    implementation(project(":api"))
    implementation(project(nmsProjectPath))
    compileOnly(paperApiDependency)
    compileOnly("com.github.retrooper:packetevents-spigot:2.12.1")
    compileOnly("com.viaversion:viaversion-api:[5.0.0,6.0.0)")
    compileOnly("org.geysermc.floodgate:api:2.2.4-SNAPSHOT")
    compileOnly("org.geysermc.geyser:api:2.9.0-SNAPSHOT")
}

tasks.processResources {
    val props = mapOf("version" to project.version)
    inputs.properties(props)
    filteringCharset = "UTF-8"
    include("plugin.yml")
    filesMatching("plugin.yml") {
        expand(props)
    }
}

tasks.jar {
    archiveBaseName.set("MarisSpoof")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    from({
        configurations.runtimeClasspath.get()
            .filter { it.name.endsWith(".jar") }
            .map { zipTree(it) }
    })
}
