plugins {
    java
}

val javaVersion = rootProject.extra["javaLanguageVersion"] as Int

java {
    toolchain.languageVersion.set(JavaLanguageVersion.of(javaVersion))
    sourceCompatibility = JavaVersion.toVersion(javaVersion)
    targetCompatibility = JavaVersion.toVersion(javaVersion)
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.release.set(javaVersion)
}

dependencies {
    compileOnly(rootProject.extra["paperApiDependency"] as String)
}
