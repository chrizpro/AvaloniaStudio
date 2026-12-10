using System.Xml.Linq;
using System.IO.Compression;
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
    public bool IncludeDesignTargets { get; set; }
    public TimelineSample? TimelineSample { get; set; }
    public string? ViewFile { get; set; }
    public string? ProjectFile { get; set; }
    public PreviewTab? PreviewTab { get; set; }
    public bool LazyTimelineProperties { get; set; }
    public string? Theme { get; set; }
    public PreviewState? State { get; set; }
    public bool ForceReload { get; set; }
}

public sealed record PreviewState(int Start, string ClassName);
public sealed record PreviewTab(int Start, int Index);

public sealed class RenderResult
{
    public byte[]? Png;
    public int PixelWidth;
    public int PixelHeight;
    public string? Error;
    public string? ErrorDetail;
    public TemplateHit[] TemplateHits = [];
    public DesignTarget[] Targets = [];
    public bool Ok => Png != null;
}

/// <summary>
/// Hosts a headless Avalonia runtime on a dedicated UI thread and renders
/// AXAML fragments to PNG frames on request.
/// </summary>
public sealed class RenderEngine
{
    private readonly TaskCompletionSource _ready = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly CancellationTokenSource _uiLifetime = new();
    private Window? _current;
    private RenderRequest? _loaded;
    private DesignTargets? _targets;
    private bool _wrapped;
    private long? _lastFrame;
    private RenderResult? _rendered;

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

    public async Task<TimelineProperty[]> InspectTimelineAsync(long frame, int start) =>
        await Dispatcher.UIThread.InvokeAsync(() => _lastFrame == frame ? _targets?.GetTimelineProperties(start) ?? [] : []);

    public async Task<StyleInspection?> InspectStyleAsync(long frame, int start) =>
        await Dispatcher.UIThread.InvokeAsync(() => _lastFrame == frame ? _targets?.InspectStyle(start) : null);

    private RenderResult RenderCore(RenderRequest req)
    {
        _lastFrame = null;
        bool stylesChanged;
        try
        {
            stylesChanged = ProjectStyles.Apply(req.ProjectFile);
        }
        catch (Exception e)
        {
            _loaded = null;
            return Fail("Could not load project styles", e);
        }
        var previous = _loaded;
        var reusable = previous != null && !req.ForceReload && !stylesChanged && _current != null &&
            previous.Xaml == req.Xaml && previous.IncludeDesignTargets == req.IncludeDesignTargets &&
            previous.Theme == req.Theme && previous.State == req.State && previous.PreviewTab == req.PreviewTab && SameSample(previous.TimelineSample, req.TimelineSample);
        var width = Math.Max(1, req.Width);
        var height = Math.Max(1, req.Height);
        var scale = EffectiveScale(req);
        if (reusable && _rendered is { } recent && EffectiveScale(previous!) == scale &&
            previous!.LazyTimelineProperties == req.LazyTimelineProperties &&
            (!_wrapped || Math.Max(1, previous.Width) == width && Math.Max(1, previous.Height) == height))
        {
            _lastFrame = req.Seq;
            return recent;
        }

        try
        {
            if (!reusable)
            {
                _loaded = null;
                _rendered = null;
                object root;
                try
                {
                    root = LoadContent(req);
                }
                catch (Exception e)
                {
                    return Fail("Could not parse AXAML", e);
                }
                var created = CreateWindow(root, req);
                _current?.Close();
                _current = created;
                _wrapped = root is not Window;
                created.SetRenderScaling(scale);
                if (req.Theme != null)
                    created.RequestedThemeVariant = req.Theme switch {
                        "Dark" => ThemeVariant.Dark, "Light" => ThemeVariant.Light,
                        "HighContrast" => new ThemeVariant("HighContrast", ThemeVariant.Dark),
                        _ => created.RequestedThemeVariant
                    };
                created.Show();
                if (req.State is { } state) _targets?.ApplyState(created, state);
            }
            else
            {
                if (_wrapped)
                {
                    if (_current!.Width != width) _current.Width = width;
                    if (_current.Height != height) _current.Height = height;
                }
                if (EffectiveScale(previous!) != scale)
                    _current!.SetRenderScaling(scale);
            }

            var window = _current!;
            using var frame = window.CaptureRenderedFrame();
            if (frame == null)
            {
                _loaded = null;
                return new RenderResult { Error = "Nothing was rendered" };
            }

            using var ms = new MemoryStream();
            frame.Save(ms, new PngBitmapEncoderOptions { CompressionLevel = CompressionLevel.Fastest });
            _rendered = new RenderResult
            {
                Png = ms.ToArray(),
                PixelWidth = frame.PixelSize.Width,
                PixelHeight = frame.PixelSize.Height,
                TemplateHits = _targets?.GetTemplateHits(window) ?? [],
                Targets = _targets?.GetBounds(window, !req.LazyTimelineProperties) ?? [],
            };
            _loaded = req;
            _lastFrame = req.Seq;
            return _rendered;
        }
        catch (Exception e)
        {
            _loaded = null;
            return Fail("Render failed", e);
        }
    }

    private readonly ProjectAssembly _projectAssembly = new();

    private object LoadContent(RenderRequest req)
    {
        _targets = null;
        var assembly = _projectAssembly.Find(req.ProjectFile);
        if (req.IncludeDesignTargets)
        {
            try
            {
                var candidate = new DesignTargets();
                var root = candidate.Parse(req.Xaml, req.TimelineSample, req.PreviewTab, assembly, req.ProjectFile, req.ViewFile);
                _targets = candidate;
                return root;
            }
            catch (Exception e)
            {
                Console.Error.WriteLine($"Could not prepare design targets: {e}");
            }
        }
        return AvaloniaRuntimeXamlLoader.Load(Sanitize(req), assembly, designMode: true);
    }

    private static double EffectiveScale(RenderRequest req) => req.Scale <= 0 ? 1.0 : req.Scale;

    private static bool SameSample(TimelineSample? first, TimelineSample? second) =>
        first == null || second == null ? first == second : first.Start == second.Start &&
        first.Values.Count == second.Values.Count &&
        first.Values.All(value => second.Values.TryGetValue(value.Key, out var other) && other == value.Value);

    private static Window CreateWindow(object root, RenderRequest req)
    {
        var preview = root switch
        {
            ResourceDictionary resources => Design.GetPreviewWith(resources),
            IStyle style => Design.GetPreviewWith(style),
            Avalonia.Controls.Templates.IDataTemplate template => Design.GetPreviewWith(template),
            _ => null,
        };
        if (preview != null)
        {
            if (root is ResourceDictionary resources) preview.Resources.MergedDictionaries.Add(resources);
            if (root is IStyle style) preview.Styles.Add(style);
            if (root is Avalonia.Controls.Templates.IDataTemplate template) preview.DataTemplates.Add(template);
            root = preview;
        }
        if (root is Control view)
        {
            var width = view.GetValue(Design.WidthProperty);
            var height = view.GetValue(Design.HeightProperty);
            if (double.IsFinite(width) && width > 0) view.Width = width;
            if (double.IsFinite(height) && height > 0) view.Height = height;
            if (view.GetValue(Design.DataContextProperty) is { } designData)
                view.DataContext = designData;
        }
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
            RequestedThemeVariant = Application.Current?.RequestedThemeVariant ?? ThemeVariant.Default,
        };
    }

    /// <summary>Removes design/compile-time-only attributes that the runtime loader can't resolve.</summary>
    private static string Sanitize(RenderRequest req)
    {
        if (string.IsNullOrWhiteSpace(req.Xaml))
            throw new InvalidOperationException("Document is empty");
        var document = XDocument.Parse(req.Xaml, LoadOptions.PreserveWhitespace);
        ProjectStyles.ExpandView(document, req.ProjectFile, req.ViewFile);
        return PreviewMarkup.ForPreview(document);
    }

    private static RenderResult Fail(string summary, Exception e) => new()
    {
        Error = $"{summary}: {e.GetBaseException().Message}",
        ErrorDetail = e.ToString(),
    };
}
