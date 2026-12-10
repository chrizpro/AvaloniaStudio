using System.Xml;
using System.Xml.Linq;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Layout;
using Avalonia.Controls.Shapes;
using Avalonia.Markup.Xaml;
using Avalonia.VisualTree;

namespace AvaloniaStudio.Previewer;

public sealed class DesignMarker : AvaloniaObject
{
    public static readonly AttachedProperty<int> IdProperty =
        AvaloniaProperty.RegisterAttached<DesignMarker, Visual, int>("Id", -1);

    public static int GetId(Visual visual) => visual.GetValue(IdProperty);
    public static void SetId(Visual visual, int value) => visual.SetValue(IdProperty, value);
}

public sealed record DesignTarget(string Kind, string Name, int Start, int End, bool Empty, bool CanDrop, bool CanDelete,
    double X, double Y, double Width, double Height, int Depth, int? ParentStart, string? InstanceName,
    GridLayout? Grid, GridPosition? Position, bool DirectChild, string? CodeBehind, DesignEvent[] Events,
    int? RootContentStart, bool CanChangeRootLayout, ElementRange[] LayoutProperties, DesignBrush[] Brushes,
    TimelineData Timeline, TimelineProperty[] TimelineProperties, string? ParentKind,
    Dictionary<string, string> LayoutValues, DesignMoveLayout? MoveLayout);
public sealed record DesignMoveLayout(double X, double Y, double Width, double Height, double ScaleX, double ScaleY);
public sealed record TemplateHit(int Start, double X, double Y, double Width, double Height);
public sealed record ElementRange(string Name, int Start, int End, bool Empty);
public sealed record DefinitionMarkup(ElementRange Section, ElementRange[] Tracks, bool Editable);
public sealed record GridTrack(double Start, double End);
public sealed record GridAxis(GridTrack[] Tracks, int MinimumCount, DefinitionMarkup? Markup);
public sealed record GridLayout(GridAxis Rows, GridAxis Columns, GridFootprint[] Occupied);
public sealed record GridFootprint(int Row, int Column, int RowSpan, int ColumnSpan);
public sealed record GridPosition(int Row, int Column, int RowSpan, int ColumnSpan, int Rows, int Columns);

internal sealed class DesignTargets
{
    private static readonly XNamespace Avalonia = "https://github.com/avaloniaui";
    private static readonly XNamespace Marker = "clr-namespace:AvaloniaStudio.Previewer;assembly=AvaloniaStudio.Previewer";
    private readonly Dictionary<int, Type?> _bindingTypes = [];
    private readonly Dictionary<int, int> _templateOffsets = [];
    private readonly Dictionary<int, Source> _sources = new();
    private readonly Dictionary<int, int> _sourceIds = new();
    private Dictionary<int, Visual> _visuals = new();

    private sealed record Source(string Kind, ElementRange Range, bool CanDrop, bool CanDelete,
        int? ParentStart, string? InstanceName, DefinitionMarkup? Rows, DefinitionMarkup? Columns,
        bool DirectChild, string? CodeBehind, DesignEvent[] Events, int? RootContentStart, bool CanChangeRootLayout,
        ElementRange[] LayoutProperties, DesignBrush[] Brushes, TimelineData Timeline, string? ParentKind);

    public object Parse(string xaml, TimelineSample? sample = null, PreviewTab? previewTab = null, System.Reflection.Assembly? assembly = null,
        string? projectFile = null, string? viewFile = null)
    {
        using var input = new StringReader(xaml);
        using var reader = XmlReader.Create(input);
        var document = XDocument.Load(reader, LoadOptions.PreserveWhitespace);
        var ranges = ReadRanges(xaml);
        var root = document.Root!;
        var codeBehind = PreviewMarkup.CodeBehind(document);
        var elements = root.DescendantsAndSelf().ToArray();
        var ids = elements.Select((element, index) => (element, index)).ToDictionary(pair => pair.element, pair => pair.index);
        var singleRoot = root.Name.Namespace == Avalonia && (root.Name.LocalName is "Window" or "UserControl");
        var content = root.Element(Avalonia + (root.Name.LocalName + ".Content"))?.Elements().FirstOrDefault()
            ?? root.Elements().FirstOrDefault(element => !element.Name.LocalName.Contains('.'));

        DefinitionMarkup? Definitions(XElement grid, string property, string item)
        {
            var section = grid.Element(Avalonia + property);
            if (section is null)
                return null;
            var entries = section.Elements().ToArray();
            return new DefinitionMarkup(ranges[ids[section]],
                entries.Where(entry => entry.Name == Avalonia + item).Select(entry => ranges[ids[entry]]).ToArray(),
                entries.All(entry => entry.Name == Avalonia + item) &&
                !section.Nodes().OfType<XText>().Any(node => !string.IsNullOrWhiteSpace(node.Value)));
        }

        for (var id = 0; id < elements.Length; id++)
        {
            var element = elements[id];
            if (element.Parent?.Name == Avalonia + "DataTemplate" && PreviewMarkup.IsControl(element))
            {
                _templateOffsets[id] = ranges[ids[element.Parent]].Start;
                element.SetAttributeValue(Marker + "DesignMarker.Id", id);
            }
            if (element.Ancestors().Any(IsTemplateOrResource)) continue;
            var builtIn = PreviewMarkup.IsControl(element);
            var type = builtIn ? PreviewMarkup.ControlType(element) : element.Name.LocalName.Contains('.') ? null :
                StyleInspection.ResolveType(element.Name.NamespaceName, element.Name.LocalName, assembly);
            if (type == null || !builtIn && !typeof(UserControl).IsAssignableFrom(type)) continue;

            var kind = element.Name.LocalName;
            var canDrop = builtIn && (kind switch
            {
                _ when typeof(Panel).IsAssignableFrom(type) => !SetsProperty(element, "Children"),
                _ when typeof(ItemsControl).IsAssignableFrom(type) =>
                    !SetsProperty(element, "Items") && !SetsProperty(element, "ItemsSource"),
                _ when typeof(Decorator).IsAssignableFrom(type) => !SetsProperty(element, "Child") && !HasContent(element),
                _ when typeof(ContentControl).IsAssignableFrom(type) => !SetsProperty(element, "Content") && !HasContent(element),
                _ => false,
            });
            var parent = element.Ancestors().Select(ancestor => _sources.GetValueOrDefault(ids[ancestor]))
                .FirstOrDefault(candidate => candidate is not null);
            var instanceName = (string?)element.Attribute("Name") ??
                (string?)element.Attribute(XName.Get("Name", "http://schemas.microsoft.com/winfx/2006/xaml"));
            var contentStart = singleRoot && element == root && content != null ? ranges[ids[content]].Start : (int?)null;
            var canChangeRootLayout = singleRoot && element == root &&
                (content == null ? canDrop : IsEmptyRootLayout(content));
            _sources.Add(id, new Source(kind, ranges[id], canDrop, element != root && (!singleRoot || element != content), parent?.Range.Start, instanceName,
                kind == "Grid" ? Definitions(element, "Grid.RowDefinitions", "RowDefinition") : null,
                kind == "Grid" ? Definitions(element, "Grid.ColumnDefinitions", "ColumnDefinition") : null,
                element.Parent is { } direct && _sources.ContainsKey(ids[direct]), codeBehind, PreviewMarkup.Events(element),
                contentStart, canChangeRootLayout, kind is "Grid" or "StackPanel" or "Canvas" or "Rectangle"
                    ? element.Elements().Where(item => item.Name.Namespace == Avalonia &&
                        item.Name.LocalName.StartsWith(kind + ".", StringComparison.Ordinal)).Select(item => ranges[ids[item]]).ToArray()
                    : [], PreviewMarkup.Brushes(element), TimelineMarkup.Read(element, type, item => ranges[ids[item]]), parent?.Kind));
            var dataType = element.AncestorsAndSelf().Attributes(XName.Get("DataType", "http://schemas.microsoft.com/winfx/2006/xaml")).FirstOrDefault();
            if (dataType != null) _bindingTypes[id] = StyleInspection.ResolveType(dataType, assembly);
            _sourceIds.Add(ranges[id].Start, id);
            element.SetAttributeValue(Marker + "DesignMarker.Id", id);
            if (sample is { } timelineSample && timelineSample.Start == ranges[id].Start)
                TimelineMarkup.Apply(element, type, timelineSample.Values);
        }

        if (_sources.Count > 0 || _templateOffsets.Count > 0)
        {
            var prefix = "avaloniaStudio";
            while (root.GetNamespaceOfPrefix(prefix) != null)
                prefix += "_";
            root.SetAttributeValue(XNamespace.Xmlns + prefix, Marker.NamespaceName);
        }

        if (previewTab is { Index: >= 0 } preview)
        {
            var tabControl = elements.FirstOrDefault(element => element.Name == Avalonia + "TabControl" &&
                ranges[ids[element]].Start == preview.Start);
            if (tabControl != null && !SetsProperty(tabControl, "ItemsSource") &&
                preview.Index < tabControl.Elements(Avalonia + "TabItem").Count())
            {
                tabControl.Element(Avalonia + "TabControl.SelectedIndex")?.Remove();
                tabControl.SetAttributeValue("SelectedIndex", preview.Index);
            }
        }

        ProjectStyles.ExpandView(document, projectFile, viewFile);
        return AvaloniaRuntimeXamlLoader.Load(PreviewMarkup.ForPreview(document), assembly, designMode: true);
    }

    public StyleInspection? InspectStyle(int start)
    {
        if (!_sourceIds.TryGetValue(start, out var id) || _visuals.GetValueOrDefault(id) is not Control control)
            return null;
        return StyleInspection.Read(control, _bindingTypes.GetValueOrDefault(id), _sources.Values
            .Where(s => !string.IsNullOrEmpty(s.InstanceName))
            .Select(s => (s.InstanceName!, _visuals.GetValueOrDefault(_sourceIds[s.Range.Start]))));
    }

    public void ApplyState(Window window, PreviewState state)
    {
        if (!_sourceIds.TryGetValue(state.Start, out var id)) return;
        var control = window.GetVisualDescendants().Prepend(window).OfType<Control>()
            .FirstOrDefault(v => DesignMarker.GetId(v) == id);
        if (control == null) return;
        if (state.ClassName.StartsWith(':')) ((IPseudoClasses)control.Classes).Set(state.ClassName, true);
        else if (state.ClassName.StartsWith('.') && state.ClassName.Length > 1) control.Classes.Add(state.ClassName[1..]);
    }

    public TemplateHit[] GetTemplateHits(Window window) => _templateOffsets.Count == 0 ? [] :
        window.GetVisualDescendants().Where(v => _templateOffsets.ContainsKey(DesignMarker.GetId(v)))
            .Select(v => {
                var rect = GetBounds(v, window);
                return new TemplateHit(_templateOffsets[DesignMarker.GetId(v)], rect.X, rect.Y, rect.Width, rect.Height);
            }).Where(hit => hit.Width > 0 && hit.Height > 0).ToArray();

    public DesignTarget[] GetBounds(Window window, bool includeTimelineProperties)
    {
        _visuals = window.GetVisualDescendants().Prepend(window)
            .Where(visual => _sources.ContainsKey(DesignMarker.GetId(visual)))
            .GroupBy(DesignMarker.GetId).ToDictionary(group => group.Key, group => group.Last());
        return _sources.Select(pair => GetTarget(pair.Value, _visuals.GetValueOrDefault(pair.Key), window,
            includeTimelineProperties)).ToArray();
    }

    public TimelineProperty[] GetTimelineProperties(int start) =>
        _sourceIds.TryGetValue(start, out var id) ? DescribeTimeline(_sources[id], _visuals.GetValueOrDefault(id)) : [];

    private static TimelineProperty[] DescribeTimeline(Source source, Visual? visual) =>
        visual == null ? [] : TimelineProperties.Describe(visual, source.ParentKind,
            source.Timeline.Tracks.Select(track => track.Property).ToHashSet());

    private static Rect GetBounds(Visual visual, Window window)
    {
        if (!visual.IsEffectivelyVisible)
            return default;
        return TranslateBounds(visual, new Rect(visual.Bounds.Size), window);
    }

    private static Rect TranslateBounds(Visual visual, Rect local, Window window)
    {
        var origin = visual.TranslatePoint(local.TopLeft, window);
        var right = visual.TranslatePoint(local.TopRight, window);
        var bottom = visual.TranslatePoint(local.BottomLeft, window);
        if (origin is not { } a || right is not { } b || bottom is not { } c ||
            Math.Abs(a.Y - b.Y) > 0.01 || Math.Abs(a.X - c.X) > 0.01 || b.X <= a.X || c.Y <= a.Y)
            return default;
        return new Rect(a.X, a.Y, b.X - a.X, c.Y - a.Y);
    }

    private static DesignTarget GetTarget(Source source, Visual? visual, Window window, bool includeTimelineProperties)
    {
        var angle = GetCanvasRotation(source, visual);
        var bounds = visual switch
        {
            null => default,
            Control control when angle is not null && control.RenderTransform is Avalonia.Media.TransformGroup group &&
                control.GetVisualParent() is Canvas canvas => TranslateBounds(canvas, TransformHandleBounds(control, group), window),
            Control control when angle is not null && control.GetVisualParent() is Canvas canvas =>
                TranslateBounds(canvas, control.Bounds, window),
            _ => GetBounds(visual, window)
        };
        var grid = visual is Grid layout ? new GridLayout(
            MeasureAxis(layout.RowDefinitions.Select(row => row.ActualHeight), layout.RowSpacing, layout.Bounds.Height,
                bounds.Height, layout.Children.Select(item => (long)Grid.GetRow(item) + Grid.GetRowSpan(item)), source.Rows),
            MeasureAxis(layout.ColumnDefinitions.Select(column => column.ActualWidth), layout.ColumnSpacing, layout.Bounds.Width,
                bounds.Width, layout.Children.Select(item => (long)Grid.GetColumn(item) + Grid.GetColumnSpan(item)), source.Columns),
            layout.Children.Select(item => GetFootprint(item,
                Math.Max(layout.RowDefinitions.Count, 1), Math.Max(layout.ColumnDefinitions.Count, 1))).ToArray())
            : null;
        var position = visual is Control child && child.GetVisualParent() is Grid parent &&
            DesignMarker.GetId(parent) >= 0 ? new GridPosition(
                Grid.GetRow(child), Grid.GetColumn(child), Grid.GetRowSpan(child), Grid.GetColumnSpan(child),
                Math.Max(parent.RowDefinitions.Count, 1), Math.Max(parent.ColumnDefinitions.Count, 1)) : null;
        var (name, start, end, empty) = source.Range;
        return new DesignTarget(source.Kind, name, start, end, empty, source.CanDrop, source.CanDelete,
            bounds.X, bounds.Y, bounds.Width, bounds.Height, visual?.GetVisualAncestors().Count() ?? 0,
            source.ParentStart, source.InstanceName, grid, position, source.DirectChild, source.CodeBehind, source.Events,
            source.RootContentStart, source.CanChangeRootLayout, source.LayoutProperties, source.Brushes, source.Timeline,
            includeTimelineProperties ? DescribeTimeline(source, visual) : [], source.ParentKind, LayoutValues(visual, angle),
            GetMoveLayout(source, visual, window, angle));
    }

    private static double? GetCanvasRotation(Source source, Visual? visual)
    {
        if (source.ParentKind != "Canvas" || visual is not Control control || !control.IsEffectivelyVisible ||
            control is not (Shape or Image or TextBlock or Button or Border) || control.GetVisualParent() is not Canvas ||
            !control.RenderTransformOrigin.Equals(RelativePoint.Center))
            return null;
        if (source.Timeline.Tracks.Any(track => track.Property.Contains("Transform.", StringComparison.Ordinal)) &&
            control.RenderTransform is Avalonia.Media.TransformGroup group)
            return group.Children.OfType<Avalonia.Media.RotateTransform>().FirstOrDefault()?.Angle ?? 0;
        if (control.RenderTransform?.Value is not { } matrix)
            return 0;
        var angle = Math.Atan2(matrix.M12, matrix.M11);
        var expected = Matrix.CreateRotation(angle);
        const double tolerance = 0.00001;
        if (Math.Abs(matrix.M11 - expected.M11) > tolerance || Math.Abs(matrix.M12 - expected.M12) > tolerance ||
            Math.Abs(matrix.M21 - expected.M21) > tolerance || Math.Abs(matrix.M22 - expected.M22) > tolerance ||
            Math.Abs(matrix.M31) > tolerance || Math.Abs(matrix.M32) > tolerance)
            return null;
        return angle * 180 / Math.PI;
    }

    private static Rect TransformHandleBounds(Control control, Avalonia.Media.TransformGroup group)
    {
        var scale = group.Children.OfType<Avalonia.Media.ScaleTransform>().FirstOrDefault();
        var offset = group.Children.OfType<Avalonia.Media.TranslateTransform>().FirstOrDefault();
        var width = control.Bounds.Width * Math.Abs(scale?.ScaleX ?? 1);
        var height = control.Bounds.Height * Math.Abs(scale?.ScaleY ?? 1);
        return new Rect(control.Bounds.Center.X - width / 2 + (offset?.X ?? 0),
            control.Bounds.Center.Y - height / 2 + (offset?.Y ?? 0), width, height);
    }

    private static DesignMoveLayout? GetMoveLayout(Source source, Visual? visual, Window window, double? angle)
    {
        if (source.ParentStart == null || visual is not Control control || !control.IsEffectivelyVisible ||
            (angle == null && control.RenderTransform is { Value.IsIdentity: false }) || control.GetVisualParent() is not Control parent ||
            source.ParentKind is not ("Canvas" or "Grid" or "StackPanel" or "WrapPanel" or "DockPanel" or "Border" or "Panel" or "Window" or "UserControl"))
            return null;
        if (source.ParentKind is "Canvas" or "Grid" or "StackPanel" or "WrapPanel" or "DockPanel" or "Panel" &&
            (DesignMarker.GetId(parent) < 0 || parent.GetType().Name != source.ParentKind))
            return null;
        var local = parent is Canvas ? new Rect(parent.Bounds.Size)
            : LayoutInformation.GetPreviousArrangeBounds(control);
        if (local is not { Width: > 0, Height: > 0 } slot)
            return null;
        var rendered = TranslateBounds(parent, slot, window);
        if (rendered.Width <= 0 || rendered.Height <= 0)
            return null;
        return new DesignMoveLayout(rendered.X, rendered.Y, rendered.Width, rendered.Height,
            rendered.Width / slot.Width, rendered.Height / slot.Height);
    }

    private static Dictionary<string, string> LayoutValues(Visual? visual, double? angle)
    {
        var values = new Dictionary<string, string>();
        if (visual is not Control control)
            return values;
        values["HorizontalAlignment"] = control.HorizontalAlignment.ToString();
        values["VerticalAlignment"] = control.VerticalAlignment.ToString();
        values["Margin"] = FormatThickness(control.Margin);
        if (angle is { } degrees)
            values["CanvasRotation"] = FormattableString.Invariant($"{degrees}");
        foreach (var (name, value) in new[] { ("Width", control.Width), ("Height", control.Height),
            ("MinWidth", control.MinWidth), ("MinHeight", control.MinHeight), ("MaxWidth", control.MaxWidth), ("MaxHeight", control.MaxHeight) })
            if (double.IsFinite(value))
                values[name] = FormattableString.Invariant($"{value}");
        if (control.GetVisualParent() is Canvas)
        {
            foreach (var (name, value) in new[] { ("Canvas.Left", Canvas.GetLeft(control)), ("Canvas.Top", Canvas.GetTop(control)),
                ("Canvas.Right", Canvas.GetRight(control)), ("Canvas.Bottom", Canvas.GetBottom(control)) })
                if (double.IsFinite(value))
                    values[name] = FormattableString.Invariant($"{value}");
        }
        if (control is StackPanel stack) {
            values["Orientation"] = stack.Orientation.ToString();
            values["Spacing"] = FormattableString.Invariant($"{stack.Spacing}");
        }
        if (control is WrapPanel wrap) {
            values["Orientation"] = wrap.Orientation.ToString();
            values["ItemSpacing"] = FormattableString.Invariant($"{wrap.ItemSpacing}");
            values["LineSpacing"] = FormattableString.Invariant($"{wrap.LineSpacing}");
        }
        if (control is DockPanel dock) values["LastChildFill"] = dock.LastChildFill.ToString();
        var padding = AvaloniaPropertyRegistry.Instance.GetRegistered(control.GetType())
            .FirstOrDefault(property => property.Name == "Padding" && property.PropertyType == typeof(Thickness) && !property.IsReadOnly);
        if (padding != null && control.GetValue(padding) is Thickness edges)
            values["Padding"] = FormatThickness(edges);
        return values;
    }

    private static string FormatThickness(Thickness edges) =>
        FormattableString.Invariant($"{edges.Left},{edges.Top},{edges.Right},{edges.Bottom}");

    private static GridFootprint GetFootprint(Control child, int rows, int columns)
    {
        var row = Math.Clamp(Grid.GetRow(child), 0, rows - 1);
        var column = Math.Clamp(Grid.GetColumn(child), 0, columns - 1);
        return new GridFootprint(row, column,
            Math.Clamp(Grid.GetRowSpan(child), 1, rows - row),
            Math.Clamp(Grid.GetColumnSpan(child), 1, columns - column));
    }

    private static GridAxis MeasureAxis(IEnumerable<double> sizes, double spacing, double localSize, double previewSize,
        IEnumerable<long> occupied, DefinitionMarkup? markup)
    {
        var scale = localSize > 0 ? previewSize / localSize : 0;
        var offset = 0.0;
        var tracks = sizes.DefaultIfEmpty(localSize).Select(size =>
        {
            var track = new GridTrack(offset * scale, (offset + size) * scale);
            offset += size + spacing;
            return track;
        }).ToArray();
        var minimum = (int)Math.Min(tracks.Length, occupied.DefaultIfEmpty(1).Max());
        return new GridAxis(tracks, minimum, markup);
    }

    private static bool SetsProperty(XElement element, string name) => element.Attribute(name) != null ||
        element.Elements().Any(child => child.Name.LocalName.EndsWith("." + name, StringComparison.Ordinal));

    private static bool IsEmptyRootLayout(XElement element) =>
        element.Name.Namespace == Avalonia && (element.Name.LocalName is "Grid" or "StackPanel" or "Canvas" or "Rectangle") &&
        !element.Attributes().Any(attribute => attribute.Name.LocalName == "Children" ||
            attribute.Name.LocalName.EndsWith(".Children", StringComparison.Ordinal)) &&
        !HasContent(element) &&
        !element.Elements().Any(child => child.Name.LocalName.EndsWith(".Children", StringComparison.Ordinal) &&
            (child.HasElements || HasContent(child)));

    private static bool HasContent(XElement element) =>
        element.Elements().Any(child => !child.Name.LocalName.Contains('.')) ||
        element.Nodes().OfType<XText>().Any(node => !string.IsNullOrWhiteSpace(node.Value));

    private static bool IsTemplateOrResource(XElement element) =>
        element.Name.LocalName.EndsWith("Template", StringComparison.Ordinal) ||
        element.Name.LocalName.EndsWith(".Resources", StringComparison.Ordinal) ||
        element.Name.LocalName is "Setter" or "ResourceDictionary";

    private static List<ElementRange> ReadRanges(string xaml)
    {
        var lines = new List<int> { 0 };
        for (var i = 0; i < xaml.Length; i++)
            if (xaml[i] == '\n')
                lines.Add(i + 1);

        using var input = new StringReader(xaml);
        using var reader = XmlReader.Create(input);
        var info = (IXmlLineInfo)reader;
        var ranges = new List<ElementRange>();
        var parents = new Stack<int>();
        while (reader.Read())
        {
            if (reader.NodeType == XmlNodeType.Element)
            {
                if (!reader.IsEmptyElement)
                    parents.Push(ranges.Count);
                ranges.Add(new ElementRange(reader.Name, lines[info.LineNumber - 1] + info.LinePosition - 2, -1, reader.IsEmptyElement));
            }
            else if (reader.NodeType == XmlNodeType.EndElement)
            {
                var index = parents.Pop();
                ranges[index] = ranges[index] with { End = lines[info.LineNumber - 1] + info.LinePosition - 3 };
            }
        }
        return ranges;
    }
}
