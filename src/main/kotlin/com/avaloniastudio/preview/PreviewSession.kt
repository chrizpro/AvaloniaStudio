package com.avaloniastudio.preview

import com.google.gson.JsonObject
import com.intellij.openapi.Disposable
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.util.concurrency.AppExecutorUtil
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.OutputStream
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicLong
import javax.imageio.ImageIO

/**
 * Owns one previewer host process: launches it, connects to its TCP port,
 * sends render requests and reports frames/errors back via [onEvent].
 * All events fire on a background thread — callers must switch to EDT themselves.
 */
class PreviewSession(private val onEvent: (Event) -> Unit) : Disposable {

    sealed interface Event {
        data object Ready : Event
        data class Frame(val seq: Long, val image: BufferedImage, val pixelWidth: Int, val pixelHeight: Int) : Event
        data class Failure(val seq: Long, val message: String, val detail: String?) : Event
        /** Something is wrong with the host itself (crash, missing dotnet, …). */
        data class Status(val text: String) : Event
    }

    private val seq = AtomicLong()
    private val executor: ExecutorService = AppExecutorUtil.createBoundedApplicationPoolExecutor(
        "AvaloniaPreview", 1
    )

    @Volatile private var process: Process? = null
    @Volatile private var socket: Socket? = null
    @Volatile private var out: OutputStream? = null
    @Volatile private var ready = false
    @Volatile private var disposed = false

    /** Queues a render request. The request is written on the session thread. */
    fun render(xaml: String, width: Int, height: Int, scale: Double): Long {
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

    private fun ensureStarted(): Boolean {
        val p = process
        if (p != null && p.isAlive && socket?.isConnected == true && !socket!!.isClosed) return true

        teardown()
        report(Event.Status("Starting preview…"))

        return try {
            val dir = PreviewerInstaller.installedDir()
            val dll = dir.resolve("AvaloniaStudio.Previewer.dll")
            val proc = ProcessBuilder("dotnet", dll.toAbsolutePath().toString())
                .redirectErrorStream(false)
                .start()
            process = proc

            val portLine = readPortLine(proc)
                ?: throw IllegalStateException("Previewer exited before announcing its port (code ${proc.exitValue()})")
            val sock = Socket("127.0.0.1", portLine)
            socket = sock
            out = sock.getOutputStream()

            // Swallow any further host stdout/stderr so it can't fill buffers.
            drainAsync(proc.inputStream)
            drainAsync(proc.errorStream)

            startReader(sock)
            true
        } catch (e: Exception) {
            thisLogger().warn("Could not start previewer host", e)
            report(Event.Status("Could not start previewer: ${e.message}"))
            teardown()
            false
        }
    }

    private fun readPortLine(proc: Process): Int? {
        val reader = proc.inputStream.bufferedReader()
        val deadline = System.currentTimeMillis() + 15_000
        var line: String? = null
        // First line must be PORT:<n>; anything else before it is logged and skipped.
        while (System.currentTimeMillis() < deadline) {
            if (reader.ready()) {
                line = reader.readLine() ?: break
                if (line.startsWith("PORT:")) return line.removePrefix("PORT:").trim().toIntOrNull()
                thisLogger().info("previewer stdout: $line")
            } else if (!proc.isAlive) {
                return null
            } else {
                Thread.sleep(25)
            }
        }
        return line?.takeIf { it.startsWith("PORT:") }
            ?.removePrefix("PORT:")?.trim()?.toIntOrNull()
    }

    private fun startReader(sock: Socket) {
        Thread({
            try {
                val inp = sock.getInputStream()
                while (!disposed) {
                    val (header, payload) = PreviewProtocol.readMessage(inp) ?: break
                    when (header.get("type")?.asString) {
                        "ready" -> {
                            ready = true
                            report(Event.Status(""))
                        }
                        "frame" -> {
                            val image = payload?.let { ImageIO.read(ByteArrayInputStream(it)) }
                            if (image != null) {
                                onEvent(
                                    Event.Frame(
                                        header.get("seq").asLong, image,
                                        header.get("width").asInt, header.get("height").asInt
                                    )
                                )
                            }
                        }
                        "error" -> onEvent(
                            Event.Failure(
                                header.get("seq")?.asLong ?: -1,
                                header.get("message")?.asString ?: "Unknown error",
                                header.get("detail")?.asString
                            )
                        )
                        "fatal" -> {
                            report(Event.Status("Previewer fatal: ${header.get("message")?.asString ?: "unknown"}"))
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                if (!disposed) thisLogger().warn("Previewer reader terminated", e)
            }
            if (!disposed) {
                report(Event.Status("Preview process stopped"))
                teardown()
            }
        }, "AvaloniaPreview-reader").apply { isDaemon = true }.start()
    }

    private fun drainAsync(stream: java.io.InputStream) {
        Thread({ stream.use { it.copyTo(OutputStream.nullOutputStream()) } }, "previewer-drain")
            .apply { isDaemon = true }.start()
    }

    private fun report(e: Event) {
        if (!disposed) onEvent(e)
    }

    @Synchronized
    private fun teardown() {
        ready = false
        try { socket?.close() } catch (_: Exception) {}
        socket = null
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
