package com.avaloniastudio.preview

import com.intellij.ide.plugins.PluginManagerCore
import com.intellij.openapi.application.PathManager
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.extensions.PluginId
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.ZipFile
import kotlin.io.path.createDirectories
import kotlin.io.path.exists
import kotlin.io.path.isDirectory
import kotlin.io.path.readText
import kotlin.io.path.writeText

/**
 * The previewer host ships inside the plugin jar under `previewer/`. It must live
 * on disk to be launched with `dotnet`, so it is extracted once per plugin version
 * into the IDE system directory.
 */
object PreviewerInstaller {

    private const val PLUGIN_ID = "com.avaloniastudio.designer"
    private const val RESOURCE_DIR = "previewer"
    private const val MARKER = "AvaloniaStudio.Previewer.dll"
    private const val STAMP_FILE = ".version"

    @Volatile
    private var cached: Path? = null

    /** Returns the directory containing the extracted previewer, extracting if needed. */
    @Synchronized
    fun installedDir(): Path {
        cached?.takeIf { it.resolve(MARKER).exists() }?.let { return it }

        val plugin = PluginManagerCore.getPlugin(PluginId.getId(PLUGIN_ID))
            ?: error("AvaloniaStudio plugin descriptor not found")
        val version = plugin.version

        val rid = previewerRid()
        val target = Path.of(PathManager.getSystemPath(), "avalonia-studio", "previewer", version, rid)
        val stamp = target.resolve(STAMP_FILE)

        if (!stamp.exists() || stamp.readText().trim() != version || !target.resolve(MARKER).exists()) {
            thisLogger().info("Extracting Avalonia previewer $version to $target")
            target.createDirectories()
            extract(plugin.pluginPath, target, rid)
            stamp.writeText(version)
        }

        cached = target
        return target
    }

    private fun extract(pluginPath: Path, target: Path, rid: String) {
        for (jar in candidateJars(pluginPath)) {
            if (extractFromJar(jar, target, rid)) {
                check(target.resolve(MARKER).exists()) { "Previewer missing after extraction from $jar" }
                return
            }
        }
        error("Install the AvaloniaStudio ZIP for $rid. This package does not contain that previewer.")
    }

    /** Jars that may contain the previewer resources, for jar- or directory-deployed plugins. */
    private fun candidateJars(pluginPath: Path): List<Path> {
        if (!pluginPath.isDirectory()) return listOf(pluginPath)
        val jars = mutableListOf<Path>()
        listJars(pluginPath.resolve("lib"), jars)
        if (jars.isEmpty()) listJars(pluginPath, jars)
        return jars
    }

    private fun listJars(dir: Path, into: MutableList<Path>) {
        if (!dir.isDirectory()) return
        Files.list(dir).use { s ->
            s.filter { it.toString().endsWith(".jar") }.forEach { into.add(it) }
        }
    }

    private fun extractFromJar(jar: Path, target: Path, rid: String): Boolean {
        return try {
            ZipFile(jar.toFile()).use { zip ->
                val prefix = "$RESOURCE_DIR/$rid/"
                if (zip.getEntry("$prefix$MARKER") == null) return false
                for (entry in zip.entries()) {
                    if (entry.isDirectory || !entry.name.startsWith(prefix)) continue
                    val dest = target.resolve(entry.name.removePrefix(prefix)).normalize()
                    check(dest.startsWith(target)) { "Invalid previewer resource path." }
                    dest.parent?.createDirectories()
                    zip.getInputStream(entry).use { input -> Files.copy(input, dest, StandardCopyOption.REPLACE_EXISTING) }
                }
                true
            }
        } catch (e: Exception) {
            thisLogger().warn("Failed to read $jar for previewer extraction", e)
            false
        }
    }

    private fun previewerRid(): String {
        val os = System.getProperty("os.name").lowercase()
        val arch = System.getProperty("os.arch").lowercase()
        val x64 = arch in setOf("amd64", "x86_64")
        return when {
            os.startsWith("windows") && x64 -> "win-x64"
            os.startsWith("mac") && arch in setOf("aarch64", "arm64") -> "osx-arm64"
            os.startsWith("linux") && x64 -> "linux-x64"
            else -> error("The Avalonia previewer does not support $os/$arch.")
        }
    }
}
