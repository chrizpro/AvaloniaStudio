package com.avaloniastudio.editing

import com.avaloniastudio.preview.PreviewerInstaller
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.util.concurrent.TimeUnit

internal data class HandlerPlan(val offset: Int, val text: String)

internal object CodeBehindHandler {
    fun plan(source: String, qualifiedClass: String, method: String, parameters: String): HandlerPlan {
        val dll = PreviewerInstaller.installedDir().resolve("AvaloniaStudio.Previewer.dll")
        val process = ProcessBuilder("dotnet", dll.toString(), "plan-handler").redirectErrorStream(true).start()
        try {
            process.outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                writer.write(JsonObject().apply {
                    addProperty("source", source)
                    addProperty("className", qualifiedClass.replace('+', '.'))
                    addProperty("method", method)
                    addProperty("parameters", parameters)
                }.toString())
            }
            check(process.waitFor(20, TimeUnit.SECONDS)) { "The C# parser timed out." }
            val output = process.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val result = JsonParser.parseString(output).asJsonObject
            result.get("error")?.takeUnless { it.isJsonNull }?.asString?.let { error(it) }
            return HandlerPlan(result.get("offset").asInt, result.get("text").asString)
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }
}
