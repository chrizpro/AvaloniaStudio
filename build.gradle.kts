plugins {
    kotlin("jvm") version "2.1.21"
    id("org.jetbrains.intellij.platform") version "2.20.1"
}

group = "com.avaloniastudio"
version = "0.0.1"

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
    description = "Publishes the Avalonia headless previewer host into build/previewer"
    // RID-specific publish: a portable publish copies every OS's native libs
    // (~550 MB). For now ship win-x64 only; publish per-RID for cross-platform.
    commandLine(
        "dotnet", "publish", "previewer",
        "-c", "Release",
        "-r", "win-x64",
        "--self-contained", "false",
        "-o", layout.buildDirectory.dir("previewer").get().asFile.absolutePath
    )
    inputs.dir("previewer")
    outputs.dir(layout.buildDirectory.dir("previewer"))
}

tasks.named<Copy>("processResources") {
    dependsOn(publishPreviewer)
    from(layout.buildDirectory.dir("previewer")) {
        into("previewer")
    }
}
