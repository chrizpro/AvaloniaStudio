using System.Text.RegularExpressions;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Headless;
using Avalonia.Markup.Xaml;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Platform;
using Avalonia.Styling;
using Avalonia.Threading;

namespace AvaloniaStudio.Previewer;

public sealed class RenderRequest
{
    public long Seq { get; set; }
    public string Xaml { get; set; } = "";
    public double Width { get; set; } = 800;
    public double Height { get; set; } = 600;
    public double Scale { get; set; } = 1.0;
}

public sealed class RenderResult
{
    public byte[]? Png;
    public int PixelWidth;
    public int PixelHeight;
    public string? Error;
    public string? ErrorDetail;
    public bool Ok => Png != null;
}

/// <summary>
/// Hosts a headless Avalonia runtime on a dedicated UI thread and renders
/// AXAML fragments to PNG frames on request.
/// </summary>
public sealed class RenderEngine
{
    private static readonly Regex XClassRegex =
        new(@"\s+x:Class=""[^""]*""", RegexOptions.Compiled);

    private readonly TaskCompletionSource _ready = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly CancellationTokenSource _uiLifetime = new();
    private Window? _current;

    /// <summary>Starts the Avalonia UI thread. Completes when the runtime is up.</summary>
    public Task StartAsync()
    {
        var thread = new Thread(() =>
        {
            try
            {
                AppBuilder.Configure<PreviewApp>()
                    .UseSkia()
                    .WithInterFont()
                    .UseHeadless(new AvaloniaHeadlessPlatformOptions
                    {
                        UseHeadlessDrawing = false,
                        FrameBufferFormat = PixelFormat.Bgra8888,
                    })
                    .SetupWithoutStarting();

                _ready.TrySetResult();
                Dispatcher.UIThread.MainLoop(_uiLifetime.Token);
            }
            catch (Exception e)
            {
                _ready.TrySetException(e);
            }
        })
        {
            IsBackground = true,
            Name = "AvaloniaUI",
        };
        if (OperatingSystem.IsWindows())
            thread.SetApartmentState(ApartmentState.STA);
        thread.Start();
        return _ready.Task;
    }

    public async Task<RenderResult> RenderAsync(RenderRequest req) =>
        await Dispatcher.UIThread.InvokeAsync(() => RenderCore(req));

    private RenderResult RenderCore(RenderRequest req)
    {
        object root;
        try
        {
            root = AvaloniaRuntimeXamlLoader.Parse(Sanitize(req.Xaml));
        }
        catch (Exception e)
        {
            return Fail("Could not parse AXAML", e);
        }

        try
        {
            var window = CreateWindow(root, req);
            _current?.Close();
            _current = window;
            window.Show();
            window.SetRenderScaling(req.Scale <= 0 ? 1.0 : req.Scale);

            using var frame = window.CaptureRenderedFrame();
            if (frame == null)
                return new RenderResult { Error = "Nothing was rendered" };

            using var ms = new MemoryStream();
            frame.Save(ms, new PngBitmapEncoderOptions());
            return new RenderResult
            {
                Png = ms.ToArray(),
                PixelWidth = frame.PixelSize.Width,
                PixelHeight = frame.PixelSize.Height,
            };
        }
        catch (Exception e)
        {
            return Fail("Render failed", e);
        }
    }

    private static Window CreateWindow(object root, RenderRequest req)
    {
        if (root is Window window)
            return window;

        if (root is not Control control)
            throw new InvalidOperationException(
                $"XAML root '{root.GetType().Name}' is not a control and cannot be previewed.");

        // Non-window roots (UserControl, Control, Panel…): host them in a
        // chromeless window on a neutral light design surface.
        return new Window
        {
            Width = Math.Max(1, req.Width),
            Height = Math.Max(1, req.Height),
            Content = control,
            WindowDecorations = WindowDecorations.None,
            Background = Brushes.White,
            RequestedThemeVariant = ThemeVariant.Light,
        };
    }

    /// <summary>Removes design/compile-time-only attributes that the runtime loader can't resolve.</summary>
    private static string Sanitize(string xaml)
    {
        if (string.IsNullOrWhiteSpace(xaml))
            throw new InvalidOperationException("Document is empty");
        return XClassRegex.Replace(xaml, "");
    }

    private static RenderResult Fail(string summary, Exception e) => new()
    {
        Error = $"{summary}: {e.GetBaseException().Message}",
        ErrorDetail = e.ToString(),
    };
}
