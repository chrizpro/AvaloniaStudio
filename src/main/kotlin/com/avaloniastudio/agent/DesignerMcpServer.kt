package com.avaloniastudio.agent

import com.avaloniastudio.editing.SvgToAxaml
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors

/** Optional, local Streamable HTTP endpoint for the editor that opened it. */
internal class DesignerMcpServer(
    private val designerTool: (String, JsonObject) -> Map<String, Any>,
) : AutoCloseable {
    private val token = UUID.randomUUID().toString()
    private val executor = Executors.newFixedThreadPool(2) { task ->
        Thread(task, "AvaloniaStudio MCP").apply { isDaemon = true }
    }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 8)
    private val host = "127.0.0.1:${server.address.port}"
    private val origin = "http://$host"
    val configuration: String
        get() = """
            {
              "mcpServers": {
                "avalonia-studio": {
                  "type": "http",
                  "url": "$origin/mcp",
                  "headers": { "Authorization": "Bearer $token" }
                }
              }
            }
        """.trimIndent()

    init {
        server.createContext("/mcp", ::handle)
        server.executor = executor
        server.start()
    }

    override fun close() {
        server.stop(0)
        executor.shutdownNow()
    }

    private fun handle(exchange: HttpExchange) {
        exchange.use {
            val headers = exchange.requestHeaders
            if (headers.getFirst("Host") != host || headers["Origin"]?.any { it != origin } == true) {
                reply(exchange, 403)
                return
            }
            if (exchange.requestURI.path != "/mcp") {
                reply(exchange, 404)
                return
            }
            val auth = headers.getFirst("Authorization").orEmpty()
            if (!MessageDigest.isEqual(auth.toByteArray(), "Bearer $token".toByteArray())) {
                exchange.responseHeaders.set("WWW-Authenticate", "Bearer")
                reply(exchange, 401)
                return
            }
            if (exchange.requestMethod != "POST") {
                exchange.responseHeaders.set("Allow", "POST")
                reply(exchange, 405)
                return
            }
            if (headers.getFirst("MCP-Protocol-Version")?.let { it !in VERSIONS } == true) {
                reply(exchange, 400)
                return
            }
            if (headers.getFirst("Content-Type")?.substringBefore(';')?.trim()?.lowercase() != "application/json") {
                reply(exchange, 415)
                return
            }
            val bytes = exchange.requestBody.readNBytes(MAX_REQUEST + 1)
            if (bytes.size > MAX_REQUEST) {
                reply(exchange, 413)
                return
            }
            val request = runCatching { JsonParser.parseString(bytes.toString(Charsets.UTF_8)).asJsonObject }.getOrNull()
            if (request == null) {
                reply(exchange, 400, error(null, -32700, "Expected a JSON-RPC object."))
                return
            }
            val id = request.get("id")
            val method = request.string("method")
            if (request.string("jsonrpc") != "2.0" || (method == null && !request.has("result") && !request.has("error"))) {
                reply(exchange, 400, error(id, -32600, "Invalid JSON-RPC request."))
                return
            }
            if (id == null || method == null) {
                reply(exchange, 202)
                return
            }
            if (!id.isJsonPrimitive || (!id.asJsonPrimitive.isNumber && !id.asJsonPrimitive.isString)) {
                reply(exchange, 400, error(null, -32600, "Invalid JSON-RPC request ID."))
                return
            }
            val params = request.get("params")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
            val result = when (method) {
                "initialize" -> mapOf(
                    "protocolVersion" to (params.string("protocolVersion")?.takeIf { it in VERSIONS } ?: VERSIONS.first()),
                    "capabilities" to mapOf("tools" to emptyMap<String, Any>()),
                    "serverInfo" to mapOf("name" to "avalonia-studio", "version" to "1.0.0"),
                    "instructions" to "Inspect the live designer before editing. Use the returned revision and UTF-16 control offsets.",
                )
                "ping" -> emptyMap<String, Any>()
                "tools/list" -> mapOf("tools" to TOOLS)
                "tools/call" -> call(params)
                else -> {
                    reply(exchange, 200, error(id, -32601, "Unknown method: $method."))
                    return
                }
            }
            reply(exchange, 200, mapOf("jsonrpc" to "2.0", "id" to id, "result" to result))
        }
    }

    private fun call(params: JsonObject): Map<String, Any> {
        val name = params.string("name").orEmpty()
        val args = params.get("arguments")?.takeIf { it.isJsonObject }?.asJsonObject ?: JsonObject()
        return try {
            when (name) {
                "convert_svg" -> content(SvgToAxaml.convert(args.string("svg") ?: error("Supply SVG text.")))
                "inspect_design", "set_layout_property", "get_preview", "insert_svg" -> designerTool(name, args)
                else -> content("Unknown tool: $name.", isError = true)
            }
        } catch (error: IllegalArgumentException) {
            content(error.message ?: "Invalid tool arguments.", isError = true)
        } catch (error: IllegalStateException) {
            content(error.message ?: "The designer is unavailable.", isError = true)
        }
    }

    private fun reply(exchange: HttpExchange, status: Int, body: Map<String, Any?>? = null) {
        exchange.responseHeaders.set("Cache-Control", "no-store")
        if (body == null) {
            exchange.sendResponseHeaders(status, -1)
            return
        }
        val encoded = GSON.toJson(body).toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
        exchange.sendResponseHeaders(status, encoded.size.toLong())
        exchange.responseBody.write(encoded)
    }

    private fun error(id: JsonElement?, code: Int, message: String): Map<String, Any?> =
        mapOf("jsonrpc" to "2.0", "id" to id, "error" to mapOf("code" to code, "message" to message))

    companion object {
        private const val MAX_REQUEST = 2 * 1024 * 1024
        private val VERSIONS = listOf("2025-11-25", "2025-06-18", "2025-03-26")
        private val GSON = Gson().newBuilder().serializeNulls().create()
        private val TOOLS = listOf(
            tool("inspect_design", "Read the current AXAML document's rendered control tree, selection, bounds and editable layout properties."),
            tool("get_preview", "Get the last rendered PNG for the current AXAML revision."),
            tool("set_layout_property", "Change one editable layout property through Rider's undoable designer edit. Inspect again after the next render.",
                "revision" to "string", "offset" to "integer", "property" to "string", "value" to "string"),
            tool("insert_svg", "Insert SVG in a container through an undoable designer edit.",
                "revision" to "string", "offset" to "integer", "svg" to "string"),
            tool("convert_svg", "Convert a supported SVG vector graphic to standalone editable AXAML.",
                "svg" to "string"),
        )

        private fun tool(name: String, description: String, vararg properties: Pair<String, String>) = mapOf(
            "name" to name,
            "description" to description,
            "inputSchema" to mapOf(
                "type" to "object",
                "properties" to properties.associate { it.first to mapOf("type" to it.second) },
                "required" to properties.map { it.first },
                "additionalProperties" to false,
            ),
        )

        fun content(text: String, isError: Boolean = false): Map<String, Any> =
            mapOf("content" to listOf(mapOf("type" to "text", "text" to text)), "isError" to isError)
    }
}

internal fun JsonObject.string(key: String): String? =
    get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString
