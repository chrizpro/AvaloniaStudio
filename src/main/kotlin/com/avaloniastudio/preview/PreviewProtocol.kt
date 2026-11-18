package com.avaloniastudio.preview

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.DataInputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Framed message protocol, mirroring previewer/Protocol.cs.
 * Wire format: [u32 LE headerLength][UTF-8 JSON header][payloadBytes?]
 */
object PreviewProtocol {

    fun writeMessage(out: OutputStream, header: JsonObject, payload: ByteArray? = null) {
        val headerBytes = header.toString().toByteArray(Charsets.UTF_8)
        synchronized(out) {
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(headerBytes.size).array())
            out.write(headerBytes)
            if (payload != null && payload.isNotEmpty()) out.write(payload)
            out.flush()
        }
    }

    /** Reads one message. Returns null on clean EOF, throws on malformed input. */
    fun readMessage(inp: InputStream): Pair<JsonObject, ByteArray?>? {
        val lenBuf = ByteArray(4)
        if (!readExactly(inp, lenBuf)) return null
        val headerLen = ByteBuffer.wrap(lenBuf).order(ByteOrder.LITTLE_ENDIAN).int
        if (headerLen <= 0 || headerLen > 64 * 1024 * 1024)
            throw IllegalStateException("Invalid header length: $headerLen")

        val headerBuf = ByteArray(headerLen)
        readExactly(inp, headerBuf)
        val header = JsonParser.parseString(String(headerBuf, Charsets.UTF_8)).asJsonObject

        var payload: ByteArray? = null
        val payloadLen = if (header.has("payloadLength")) header.get("payloadLength").asLong else 0L
        if (payloadLen > 0) {
            require(payloadLen <= 256L * 1024 * 1024) { "Invalid payload length: $payloadLen" }
            val buf = ByteArray(payloadLen.toInt())
            readExactly(inp, buf)
            payload = buf
        }
        return header to payload
    }

    private fun readExactly(inp: InputStream, buffer: ByteArray): Boolean {
        var total = 0
        while (total < buffer.size) {
            val n = try {
                inp.read(buffer, total, buffer.size - total)
            } catch (e: EOFException) {
                return false
            }
            if (n < 0) return false
            total += n
        }
        return true
    }
}
