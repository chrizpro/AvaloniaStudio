package com.avaloniastudio.preview

import com.google.gson.JsonObject
import com.intellij.openapi.Disposable
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.util.concurrency.AppExecutorUtil
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.OutputStream
import java.io.IOException
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicLong
import javax.imageio.ImageIO

/**
 * Owns one previewer host process: launches it, connects to its TCP port,
 * sends render requests and reports frames/errors back via [onEvent].
 * All events fire on a background thread — callers must switch to EDT themselves.
 */
internal class PreviewSession(private val onEvent: (Event) -> Unit) : Disposable {

    sealed interface Event {
        data class Ready(val controls: List<String>) : Event
        data class Frame(val seq: Long, val image: BufferedImage, val targets: List<DesignTarget>, val templateHits: List<TemplateHit>) : Event
        data class TimelineProperties(val frame: Long, val start: Int, val properties: List<TimelineProperty>, val origins: Map<String, String>, val bindings: List<String>,
            val candidates: Map<String, List<StyleCandidate>>, val inspector: List<InspectorProperty>) : Event
        data class Failure(val seq: Long, val message: String, val detail: String?) : Event
        /** Something is wrong with the host itself (crash, missing dotnet, …). */
        data class Status(val text: String, val terminal: Boolean = true) : Event
    }

    private val seq = AtomicLong()
    private val executor: ExecutorService = AppExecutorUtil.createBoundedApplicationPoolExecutor(
        "AvaloniaPreview", 1
    )

    @Volatile private var process: Process? = null
    @Volatile private var socket: Socket? = null
    @Volatile private var out: OutputStream? = null
    @Volatile private var disposed = false

    /** Queues a render request. The request is written on the session thread. */
    fun render(xaml: String, width: Int, height: Int, scale: Double,
               sample: TimelineSample? = null, projectFile: String? = null, previewTab: Pair<Int, Int>? = null,
               forceReload: Boolean = false, theme: String? = null, state: Pair<Int, String>? = null, viewFile: String? = null): Long {
        val id = seq.incrementAndGet()
        executor.execute {
            if (disposed) return@execute
            try {
                if (!ensureStarted()) return@execute
                val msg = JsonObject().apply {
                    addProperty("type", "render")
                    addProperty("seq", id)
                    addProperty("xaml", xaml)
                    addProperty("width", width.coerceAtLeast(1))
                    addProperty("height", height.coerceAtLeast(1))
                    addProperty("scale", scale)
                    addProperty("designTargets", true)
                    addProperty("lazyTimelineProperties", true)
                    if (theme != null) addProperty("theme", theme)
                    if (state != null) add("state", JsonObject().apply {
                        addProperty("start", state.first)
                        addProperty("className", state.second)
                    })
                    if (forceReload) addProperty("forceReload", true)
                    if (viewFile != null) addProperty("viewFile", viewFile)
                    if (projectFile != null) addProperty("projectFile", projectFile)
                    if (previewTab != null) add("previewTab", JsonObject().apply {
                        addProperty("start", previewTab.first)
                        addProperty("index", previewTab.second)
                    })
                    if (sample != null) add("timelineSample", JsonObject().apply {
                        addProperty("start", sample.start)
                        add("values", JsonObject().apply {
                            sample.values.forEach { (name, value) -> addProperty(name, value) }
                        })
                    })
                }
                PreviewProtocol.writeMessage(out!!, msg)
            } catch (e: Exception) {
                thisLogger().warn("Render request failed", e)
                report(Event.Status("Preview request failed: ${e.message}"))
                teardown()
            }
        }
        return id
    }

    fun restart() {
        executor.execute { if (!disposed) teardown() }
    }

    fun inspectTimeline(frame: Long, start: Int) {
        executor.execute {
            val writer = out ?: return@execute
            try {
                PreviewProtocol.writeMessage(writer, JsonObject().apply {
                    addProperty("type", "inspectTimeline")
                    addProperty("frame", frame)
                    addProperty("start", start)
                })
            } catch (error: IOException) {
                thisLogger().debug("Timeline inspection could not reach the preview process", error)
            }
        }
    }

    private fun ensureStarted(): Boolean {
        val p = process
        if (p != null && p.isAlive && socket?.isConnected == true && !socket!!.isClosed) return true

        teardown()
        report(Event.Status("Starting preview…", terminal = false))

        return try {
            val dir = PreviewerInstaller.installedDir()
            val dll = dir.resolve("AvaloniaStudio.Previewer.dll")
            val proc = try {
                ProcessBuilder(dotnetCommand(), dll.toAbsolutePath().toString()).redirectErrorStream(true).start()
            } catch (e: IOException) {
                throw IllegalStateException("Could not run dotnet. Install the .NET 8 runtime and make dotnet available to Rider.", e)
            }
            process = proc

            val stdout = proc.inputStream.bufferedReader()
            val portLine = readPortLine(proc, stdout)
            val sock = Socket("127.0.0.1", portLine)
            socket = sock
            out = sock.getOutputStream()

            Thread({ stdout.use { reader -> while (reader.readLine() != null) Unit } }, "previewer-drain")
                .apply { isDaemon = true }.start()

            startReader(sock)
            true
        } catch (e: Exception) {
            thisLogger().warn("Could not start previewer host", e)
            report(Event.Status("Could not start previewer: ${e.message}"))
            teardown()
            false
        }
    }

    private fun dotnetCommand(): String {
        val windows = System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
        val executable = if (windows) "dotnet.exe" else "dotnet"
        val roots = listOfNotNull(
            System.getenv("DOTNET_ROOT"), System.getenv("ProgramFiles")?.let { Path.of(it, "dotnet").toString() },
            Path.of(System.getProperty("user.home"), ".dotnet").toString(),
            "/usr/local/share/dotnet", "/opt/homebrew/bin", "/usr/share/dotnet", "/usr/bin",
        )
        val fromPath = System.getenv("PATH").orEmpty().split(java.io.File.pathSeparator).filter(String::isNotBlank)
        return (fromPath + roots).asSequence().map { Path.of(it, executable) }.firstOrNull(Files::isExecutable)
            ?.toString() ?: executable
    }

    private fun readPortLine(proc: Process, reader: java.io.BufferedReader): Int {
        val deadline = System.currentTimeMillis() + 15_000
        var missingRuntime = false
        // First line must be PORT:<n>; anything else before it is logged and skipped.
        while (System.currentTimeMillis() < deadline) {
            if (reader.ready()) {
                val line = reader.readLine() ?: break
                if (line.startsWith("PORT:"))
                    return line.removePrefix("PORT:").trim().toIntOrNull()?.takeIf { it in 1..65535 }
                        ?: error("Previewer reported an invalid port.")
                if (line.contains("You must install or update .NET") || line.contains("compatible framework version"))
                    missingRuntime = true
                thisLogger().info("previewer stdout: $line")
            } else if (!proc.isAlive) {
                break
            } else {
                Thread.sleep(25)
            }
        }
        if (missingRuntime) error("The previewer needs a compatible .NET 8 runtime.")
        if (!proc.isAlive) error("Previewer exited during startup (code ${proc.exitValue()}).")
        error("Previewer did not start within 15 seconds. Use Restart Preview to retry.")
    }

    private fun startReader(sock: Socket) {
        Thread({
            try {
                val inp = sock.getInputStream()
                while (!disposed && socket === sock) {
                    val (header, payload) = PreviewProtocol.readMessage(inp) ?: break
                    when (header.get("type")?.asString) {
                        "ready" -> report(Event.Ready(header.getAsJsonArray("controls")?.map { it.asString }.orEmpty()))
                        "frame" -> {
                            val image = payload?.let { ImageIO.read(ByteArrayInputStream(it)) }
                            if (image != null) {
                                onEvent(
                                    Event.Frame(
                                        header.get("seq").asLong, image,
                                        header.getAsJsonArray("targets")?.map { DesignTarget.read(it.asJsonObject) }.orEmpty(),
                                        header.getAsJsonArray("templateHits")?.map { TemplateHit.read(it.asJsonObject) }.orEmpty()
                                    )
                                )
                            }
                        }
                        "timelineProperties" -> report(Event.TimelineProperties(
                            header.get("frame").asLong, header.get("start").asInt,
                            header.getAsJsonArray("properties").map { TimelineProperty.read(it.asJsonObject) },
                            header.objectOrNull("inspection")?.objectOrNull("values")?.entrySet()?.associate { it.key to it.value.asString }.orEmpty(),
                            header.objectOrNull("inspection")?.getAsJsonArray("bindings")?.map { it.asString }.orEmpty(),
                            header.objectOrNull("inspection")?.objectOrNull("candidates")?.entrySet()?.associate { (name, rows) ->
                                name to rows.asJsonArray.map { StyleCandidate.read(it.asJsonObject) }
                            }.orEmpty(),
                            header.objectOrNull("inspection")?.getAsJsonArray("properties")
                                ?.map { InspectorProperty.read(it.asJsonObject) }.orEmpty(),
                        ))
                        "error" -> onEvent(
                            Event.Failure(
                                header.get("seq")?.asLong ?: -1,
                                header.get("message")?.asString ?: "Unknown error",
                                header.get("detail")?.asString
                            )
                        )
                        "fatal" -> {
                            finishReader(sock, "Previewer error: ${header.get("message")?.asString ?: "unknown"}")
                            return@Thread
                        }
                    }
                }
            } catch (e: Exception) {
                if (!disposed && socket === sock) thisLogger().warn("Previewer reader terminated", e)
            }
            finishReader(sock, "Preview process stopped. Use Restart Preview to reconnect.")
        }, "AvaloniaPreview-reader").apply { isDaemon = true }.start()
    }

    @Synchronized
    private fun finishReader(readerSocket: Socket, message: String) {
        if (disposed || socket !== readerSocket) return
        teardown()
        report(Event.Status(message))
    }

    private fun report(e: Event) {
        if (!disposed) onEvent(e)
    }

    @Synchronized
    private fun teardown() {
        val oldSocket = socket
        socket = null
        try { oldSocket?.close() } catch (_: Exception) {}
        out = null
        process?.takeIf { it.isAlive }?.destroy()
        process = null
    }

    override fun dispose() {
        disposed = true
        teardown()
        executor.shutdownNow()
    }
}
