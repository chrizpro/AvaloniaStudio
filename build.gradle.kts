plugins {
    kotlin("jvm") version "2.1.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "com.avaloniastudio"
version = "0.15.0"

repositories {
    mavenCentral()
    intellijPlatform {
        defaultRepositories()
    }
}

dependencies {
    intellijPlatform {
        rider("2025.3")
    }
}

kotlin {
    jvmToolchain(17)
}

val supportedPreviewerRids = setOf("win-x64", "osx-arm64", "linux-x64")
val previewerRid = providers.gradleProperty("previewerRid").orElse(providers.provider {
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase()
    val x64 = arch in setOf("amd64", "x86_64")
    when {
        os.startsWith("windows") && x64 -> "win-x64"
        os.startsWith("mac") && arch in setOf("aarch64", "arm64") -> "osx-arm64"
        os.startsWith("linux") && x64 -> "linux-x64"
        else -> error("Unsupported previewer build host: $os/$arch. Choose -PpreviewerRid explicitly.")
    }
})
val previewerOutput = layout.buildDirectory.dir(previewerRid.map { rid -> "previewer/$rid" })
val pluginVersion = version.toString()

intellijPlatform {
    pluginConfiguration {
        this.version = project.version.toString()
        name = "AvaloniaStudio"
        description = "WYSIWYG Avalonia AXAML designer for Rider"
        ideaVersion {
            sinceBuild = "253"
        }
    }

    signing {
        certificateChain.set(providers.environmentVariable("CERTIFICATE_CHAIN"))
        privateKey.set(providers.environmentVariable("PRIVATE_KEY"))
        password.set(providers.environmentVariable("PRIVATE_KEY_PASSWORD"))
    }

    publishing {
        token.set(providers.environmentVariable("PUBLISH_TOKEN"))
        channels.set(listOf("stable"))
    }
}

val publishPreviewer = tasks.register<Exec>("publishPreviewer") {
    description = "Publishes the Avalonia previewer for the selected platform."
    val rid = previewerRid.get()
    require(rid in supportedPreviewerRids) { "Unsupported previewer RID: $rid" }
    commandLine(
        "dotnet", "publish", "previewer",
        "-c", "Release",
        "-r", rid,
        "--self-contained", "false",
        "-p:UseAppHost=false",
        "-o", previewerOutput.get().asFile.absolutePath
    )
    inputs.files(fileTree("previewer") {
        include("**/*.cs", "*.csproj")
        exclude("bin/**", "obj/**")
    })
    outputs.dir(previewerOutput)
}

tasks.named<Copy>("processResources") {
    dependsOn(publishPreviewer)
    from(previewerOutput) {
        into("previewer/${previewerRid.get()}")
    }
}

tasks.named<Zip>("buildPlugin") {
    archiveFileName.set(previewerRid.map { "AvaloniaStudio-$pluginVersion-$it.zip" })
}

tasks.register<JavaExec>("designerSmoke") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    classpath(fileTree(intellijPlatform.platformPath.resolve("lib").toFile()) { include("*.jar") })
    mainClass.set("com.avaloniastudio.DesignerSmoke")
}
