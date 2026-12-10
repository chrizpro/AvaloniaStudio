using System.Net;
using System.Net.Sockets;
using System.Text.Json;
using AvaloniaStudio.Previewer;

if (args is ["plan-handler"])
    return await HandlerPlanner.RunAsync();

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

await Protocol.WriteMessageAsync(stream, new { type = "ready", version = 1, controls = PreviewMarkup.PaletteControls() }, null, ct);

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
                    IncludeDesignTargets = root.TryGetProperty("designTargets", out var dt) && dt.GetBoolean(),
                    LazyTimelineProperties = root.TryGetProperty("lazyTimelineProperties", out var lazy) && lazy.GetBoolean(),
                    ForceReload = root.TryGetProperty("forceReload", out var force) && force.GetBoolean(),
                    Theme = root.TryGetProperty("theme", out var theme) ? theme.GetString() : null,
                    State = root.TryGetProperty("state", out var state)
                        ? state.Deserialize<PreviewState>(new JsonSerializerOptions(JsonSerializerDefaults.Web)) : null,
                    ViewFile = root.TryGetProperty("viewFile", out var view) ? view.GetString() : null,
                    ProjectFile = root.TryGetProperty("projectFile", out var project) ? project.GetString() : null,
                    PreviewTab = root.TryGetProperty("previewTab", out var tab)
                        ? tab.Deserialize<PreviewTab>(new JsonSerializerOptions(JsonSerializerDefaults.Web)) : null,
                    TimelineSample = root.TryGetProperty("timelineSample", out var sample)
                        ? sample.Deserialize<TimelineSample>(new JsonSerializerOptions(JsonSerializerDefaults.Web)) : null,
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
                            templateHits = result.TemplateHits,
                            targets = result.Targets.Select(target => new
                            {
                                kind = target.Kind, name = target.Name, start = target.Start, end = target.End,
                                empty = target.Empty, canDrop = target.CanDrop, canDelete = target.CanDelete,
                                x = target.X, y = target.Y, width = target.Width,
                                height = target.Height, depth = target.Depth,
                                parentStart = target.ParentStart, instanceName = target.InstanceName,
                                grid = target.Grid, position = target.Position,
                                directChild = target.DirectChild, codeBehind = target.CodeBehind, events = target.Events,
                                rootContentStart = target.RootContentStart, canChangeRootLayout = target.CanChangeRootLayout,
                                layoutProperties = target.LayoutProperties, brushes = target.Brushes, timeline = target.Timeline,
                                timelineProperties = target.TimelineProperties,
                                parentKind = target.ParentKind, layoutValues = target.LayoutValues,
                                moveLayout = target.MoveLayout,
                            }),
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
            case "inspectTimeline":
            {
                var frame = root.GetProperty("frame").GetInt64();
                var start = root.GetProperty("start").GetInt32();
                StyleInspection? inspection = null;
                TimelineProperty[] properties;
                try
                {
                    properties = await engine.InspectTimelineAsync(frame, start);
                    inspection = await engine.InspectStyleAsync(frame, start);
                }
                catch (Exception e)
                {
                    Console.Error.WriteLine($"Could not inspect timeline properties: {e}");
                    properties = [];
                }
                await Protocol.WriteMessageAsync(stream, new { type = "timelineProperties", frame, start, properties, inspection }, null, ct);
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
