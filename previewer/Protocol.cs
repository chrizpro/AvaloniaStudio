using System.Buffers.Binary;
using System.Text.Json;

namespace AvaloniaStudio.Previewer;

/// <summary>
/// Framed message protocol over a stream.
/// Wire format: [u32 LE headerLength][UTF-8 JSON header][payloadBytes?]
/// </summary>
public static class Protocol
{
    private static readonly JsonSerializerOptions JsonOptions = new() { PropertyNamingPolicy = JsonNamingPolicy.CamelCase };
    public sealed record Message(JsonDocument Header, byte[]? Payload) : IDisposable
    {
        public void Dispose() => Header.Dispose();
    }

    /// <summary>Reads one message. Returns null on clean EOF.</summary>
    public static async Task<Message?> ReadMessageAsync(Stream stream, CancellationToken ct)
    {
        var lenBuf = new byte[4];
        if (!await ReadExactlyAsync(stream, lenBuf, ct))
            return null;

        var headerLen = BinaryPrimitives.ReadUInt32LittleEndian(lenBuf);
        if (headerLen is 0 or > 64 * 1024 * 1024)
            throw new InvalidDataException($"Invalid header length: {headerLen}");

        var headerBuf = new byte[headerLen];
        await ReadExactlyAsync(stream, headerBuf, ct);
        var header = JsonDocument.Parse(headerBuf);

        byte[]? payload = null;
        if (header.RootElement.TryGetProperty("payloadLength", out var pl) && pl.GetInt64() > 0)
        {
            var n = pl.GetInt64();
            if (n > 256 * 1024 * 1024)
                throw new InvalidDataException($"Invalid payload length: {n}");
            payload = new byte[n];
            await ReadExactlyAsync(stream, payload, ct);
        }
        return new Message(header, payload);
    }

    public static async Task WriteMessageAsync(Stream stream, object header, byte[]? payload, CancellationToken ct)
    {
        var headerJson = JsonSerializer.SerializeToUtf8Bytes(header, JsonOptions);
        var lenBuf = new byte[4];
        BinaryPrimitives.WriteUInt32LittleEndian(lenBuf, (uint)headerJson.Length);
        await stream.WriteAsync(lenBuf, ct);
        await stream.WriteAsync(headerJson, ct);
        if (payload is { Length: > 0 })
            await stream.WriteAsync(payload, ct);
        await stream.FlushAsync(ct);
    }

    private static async Task<bool> ReadExactlyAsync(Stream stream, byte[] buffer, CancellationToken ct)
    {
        var total = 0;
        while (total < buffer.Length)
        {
            var n = await stream.ReadAsync(buffer.AsMemory(total, buffer.Length - total), ct);
            if (n == 0) return false;
            total += n;
        }
        return true;
    }
}
