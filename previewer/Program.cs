using System.Net;
using System.Net.Sockets;
using System.Text.Json;
using AvaloniaStudio.Previewer;

var engine = new RenderEngine();
var listener = new TcpListener(IPAddress.Loopback, 0);
listener.Start();

Console.Out.WriteLine($"PORT:{((IPEndPoint)listener.LocalEndpoint).Port}");
Console.Out.Flush();

using var client = await listener.AcceptTcpClientAsync();
await using var stream = client.GetStream();
var ct = new CancellationTokenSource().Token;

try
{
    await engine.StartAsync();
}
catch (Exception e)
{
    await Protocol.WriteMessageAsync(stream, new { type = "fatal", message = e.ToString() }, null, ct);
    return 1;
}

await Protocol.WriteMessageAsync(stream, new { type = "ready", version = 1 }, null, ct);

while (await Protocol.ReadMessageAsync(stream, ct) is { } msg)
{
    using (msg)
    {
        var root = msg.Header.RootElement;
        var type = root.TryGetProperty("type", out var t) ? t.GetString() : null;

        switch (type)
        {
            case "render":
            {
                var req = new RenderRequest
                {
                    Seq = root.TryGetProperty("seq", out var s) ? s.GetInt64() : 0,
                    Xaml = root.TryGetProperty("xaml", out var x) ? x.GetString() ?? "" : "",
                    Width = root.TryGetProperty("width", out var w) ? w.GetDouble() : 800,
                    Height = root.TryGetProperty("height", out var h) ? h.GetDouble() : 600,
                    Scale = root.TryGetProperty("scale", out var sc) ? sc.GetDouble() : 1.0,
                };

                try
                {
                    var result = await engine.RenderAsync(req);
                    if (result.Ok)
                    {
                        await Protocol.WriteMessageAsync(stream, new
                        {
                            type = "frame",
                            seq = req.Seq,
                            width = result.PixelWidth,
                            height = result.PixelHeight,
                            payloadLength = result.Png!.Length,
                        }, result.Png, ct);
                    }
                    else
                    {
                        await Protocol.WriteMessageAsync(stream, new
                        {
                            type = "error",
                            seq = req.Seq,
                            message = result.Error,
                            detail = result.ErrorDetail,
                        }, null, ct);
                    }
                }
                catch (Exception e)
                {
                    await Protocol.WriteMessageAsync(stream, new
                    {
                        type = "error",
                        seq = req.Seq,
                        message = e.GetBaseException().Message,
                        detail = e.ToString(),
                    }, null, ct);
                }
                break;
            }
            case "ping":
                await Protocol.WriteMessageAsync(stream, new { type = "pong" }, null, ct);
                break;
            case "shutdown":
                return 0;
        }
    }
}

return 0;
