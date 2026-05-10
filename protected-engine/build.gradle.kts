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
    implementation(project(":api"))
}

val protectedClassName = "me/maris/marisspoof/protectedengine/RemoteProtectedProbeEngine.class"
val exportTarget = File("C:/Users/dltmm/Documents/Bot/protected/marisspoof/RemoteProtectedProbeEngine.class")

tasks.register<Copy>("exportProtectedEngine") {
    dependsOn(tasks.named("classes"))
    from(layout.buildDirectory.file("classes/java/main/$protectedClassName"))
    into(exportTarget.parentFile)
    rename { "RemoteProtectedProbeEngine.class" }
}

tasks.named("build") {
    dependsOn("exportProtectedEngine")
}
