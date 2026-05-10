plugins {
    base
}

group = "me.maris"
version = "1.0"

val marisTarget = providers.gradleProperty("marisTarget").orElse("paper-1_21").get()
val normalizedTarget = marisTarget.replace('.', '_')

data class TargetSpec(
    val paperApi: String,
    val javaVersion: Int,
    val nmsProject: String
)

val targetSpec = when (normalizedTarget) {
    "paper-1_20" -> TargetSpec(
        paperApi = "io.papermc.paper:paper-api:1.20.6-R0.1-SNAPSHOT",
        javaVersion = 21,
        nmsProject = ":nms-v1_20"
    )
    "paper-1_21" -> TargetSpec(
        paperApi = "io.papermc.paper:paper-api:1.21.1-R0.1-SNAPSHOT",
        javaVersion = 21,
        nmsProject = ":nms-v1_21"
    )
    "paper-26_1_2" -> TargetSpec(
        paperApi = "io.papermc.paper:paper-api:26.1.2.build.+",
        javaVersion = 25,
        nmsProject = ":nms-v26_1_2"
    )
    else -> error("Unsupported marisTarget '$marisTarget'. Use paper-1_20, paper-1_21, or paper-26_1_2.")
}

extra["marisTarget"] = normalizedTarget
extra["paperApiDependency"] = targetSpec.paperApi
extra["javaLanguageVersion"] = targetSpec.javaVersion
extra["javaReleaseVersion"] = targetSpec.javaVersion
extra["nmsProjectPath"] = targetSpec.nmsProject

allprojects {
    group = rootProject.group
    version = rootProject.version

    repositories {
        mavenCentral()
        maven("https://repo.papermc.io/repository/maven-public/")
        maven("https://repo.codemc.io/repository/maven-releases/")
        maven("https://repo.viaversion.com")
        maven("https://repo.opencollab.dev/main/")
    }
}

tasks.named("build") {
    dependsOn(":protected-engine:exportProtectedEngine", ":core:build")
}

tasks.named("assemble") {
    dependsOn(":protected-engine:exportProtectedEngine", ":core:assemble")
}
