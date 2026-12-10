using System.Globalization;
using System.Xml.Linq;

namespace AvaloniaStudio.Previewer;

public sealed record AnimationKey(double Time, string Value, double[]? Curve = null);
public sealed record AnimationTrack(string Property, int Duration, double[]? Curve, AnimationKey[] Keys);
public sealed record TimelineData(ElementRange? Styles, ElementRange? Style, bool Editable, AnimationTrack[] Tracks);
public sealed record TimelineSample(int Start, Dictionary<string, string> Values);

internal static class TimelineMarkup
{
    private static readonly XNamespace Avalonia = "https://github.com/avaloniaui";
    private const string Marker = "AvaloniaStudio timeline";
    private const string Held = "AvaloniaStudio held value";
    private static readonly CultureInfo Culture = CultureInfo.InvariantCulture;

    public static bool IsGeneratedStyle(XElement element) => element.Name == Avalonia + "Style" &&
        element.Nodes().OfType<XComment>().Any(comment => comment.Value.Trim() == Marker);

    private static bool IsHeld(XElement frame)
    {
        var node = frame.PreviousNode;
        while (node is XText text && string.IsNullOrWhiteSpace(text.Value))
            node = node.PreviousNode;
        return node is XComment comment && comment.Value.Trim() == Held;
    }

    public static TimelineData Read(XElement element, Type type, Func<XElement, ElementRange> range)
    {
        var styles = element.Elements().FirstOrDefault(child =>
            child.Name.Namespace == Avalonia && child.Name.LocalName.EndsWith(".Styles", StringComparison.Ordinal));
        var style = styles?.Elements().FirstOrDefault(IsGeneratedStyle);
        var canEdit = element.Attribute("Styles") == null;
        var tracks = Array.Empty<AnimationTrack>();
        if (style != null)
        {
            var animations = style.Element(Avalonia + "Style.Animations");
            var properties = TimelineProperties.Registered(type);
            var parsed = animations?.Elements(Avalonia + "Animation").Select(item => ReadTrack(item, properties)).ToArray();
            if (parsed == null || parsed.Any(track => track == null) ||
                style.Elements().Count() != 1 || animations!.Elements().Count() != parsed.Length ||
                parsed.OfType<AnimationTrack>().Select(track => track.Property).Distinct().Count() != parsed.Length)
                canEdit = false;
            tracks = parsed?.OfType<AnimationTrack>().ToArray() ?? [];
        }
        return new TimelineData(styles is null ? null : range(styles), style is null ? null : range(style), canEdit, tracks);
    }

    private static AnimationTrack? ReadTrack(XElement animation, Dictionary<string, global::Avalonia.AvaloniaProperty> properties)
    {
        if (animation.Attributes().Any(attribute => !attribute.IsNamespaceDeclaration &&
                attribute.Name.LocalName is not ("Duration" or "FillMode")) ||
            (string?)animation.Attribute("FillMode") != "Forward" ||
            !TimeSpan.TryParse((string?)animation.Attribute("Duration"), Culture, out var duration) ||
            duration.TotalMilliseconds is < 1 or > int.MaxValue)
            return null;
        var easing = animation.Element(Avalonia + "Animation.Easing")?.Element(Avalonia + "SplineEasing");
        double[]? curve = null;
        if (animation.Element(Avalonia + "Animation.Easing") != null)
        {
            if (easing == null)
                return null;
            curve = new[] { "X1", "Y1", "X2", "Y2" }.Select(name =>
                double.TryParse((string?)easing.Attribute(name), NumberStyles.Float, Culture, out var value)
                    ? value : double.NaN).ToArray();
            if (curve.Any(value => !double.IsFinite(value) || value is < 0 or > 1))
                return null;
        }
        var frames = animation.Elements(Avalonia + "KeyFrame").ToArray();
        if (animation.Elements().Any(child => child.Name.LocalName is not ("KeyFrame" or "Animation.Easing")))
            return null;
        string? property = null;
        var keys = new List<AnimationKey>();
        foreach (var frame in frames)
        {
            var setter = frame.Elements(Avalonia + "Setter").FirstOrDefault();
            var name = (string?)setter?.Attribute("Property");
            var cue = (string?)frame.Attribute("Cue");
            var keyTime = (string?)frame.Attribute("KeyTime");
            double milliseconds;
            if (keyTime != null && cue == null && TimeSpan.TryParse(keyTime, Culture, out var time))
                milliseconds = time.TotalMilliseconds;
            else if (keyTime == null && cue != null && cue.EndsWith('%') &&
                double.TryParse(cue[..^1], NumberStyles.Float, Culture, out var percent))
                milliseconds = percent / 100 * duration.TotalMilliseconds;
            else return null;
            var spline = (string?)frame.Attribute("KeySpline");
            double[]? segment = null;
            if (spline != null)
            {
                segment = spline.Split(',').Select(value => double.TryParse(value, NumberStyles.Float, Culture, out var n)
                    ? n : double.NaN).ToArray();
                if (segment.Length != 4 || segment.Any(n => !double.IsFinite(n) || n < 0 || n > 1)) return null;
            }
            var value = (string?)setter?.Attribute("Value");
            if (name == null || frame.Elements().Count() != 1 ||
                frame.Attributes().Any(attribute => !attribute.IsNamespaceDeclaration && attribute.Name.LocalName is not ("Cue" or "KeyTime" or "KeySpline")) ||
                setter!.Attributes().Any(attribute => !attribute.IsNamespaceDeclaration &&
                    attribute.Name.LocalName is not ("Property" or "Value")) ||
                !double.IsFinite(milliseconds) || milliseconds < 0 || milliseconds > duration.TotalMilliseconds ||
                string.IsNullOrWhiteSpace(value) || value.TrimStart().StartsWith('{'))
                return null;
            name = name.Trim('(', ')').Split(':').Last();
            if (!properties.TryGetValue(name, out var registered) || registered.IsReadOnly || registered.IsDirect ||
                TimelineProperties.Kind(registered) == null || (property != null && property != name))
                return null;
            var normalized = TimelineProperties.Normalize(registered, value);
            if (normalized == null)
                return null;
            property = name;
            if (!IsHeld(frame))
                keys.Add(new AnimationKey(Math.Round(milliseconds), normalized, segment));
        }
        return property == null || keys.Count == 0 || keys.Select(key => key.Time).Distinct().Count() != keys.Count
            ? null : new AnimationTrack(property, (int)duration.TotalMilliseconds,
            curve, keys.OrderBy(key => key.Time).ToArray());
    }

    public static void Apply(XElement element, Type type, Dictionary<string, string> values)
    {
        var properties = TimelineProperties.Registered(type);
        var transforms = new XElement(Avalonia + "TransformGroup");
        foreach (var (name, value) in values)
        {
            if (!properties.TryGetValue(name, out var property) || property.IsReadOnly || property.IsDirect ||
                TimelineProperties.Kind(property) == null || TimelineProperties.Normalize(property, value) is not { } text)
                continue;
            if (TimelineProperties.IsTransformChannel(property))
            {
                var owner = Avalonia + property.OwnerType.Name;
                var transform = transforms.Element(owner);
                if (transform == null) {
                    transform = new XElement(owner);
                    transforms.Add(transform);
                }
                transform.SetAttributeValue(property.Name, text);
                continue;
            }
            var attribute = element.Attributes().FirstOrDefault(item => item.Name.LocalName == name);
            var suffix = name.Contains('.') ? name : "." + name;
            foreach (var child in element.Elements().Where(child => child.Name.Namespace == Avalonia &&
                (child.Name.LocalName == suffix || suffix.StartsWith('.') && child.Name.LocalName.EndsWith(suffix))).ToArray())
                child.Remove();
            if (attribute == null)
                element.SetAttributeValue(name.Contains('.') && !string.IsNullOrEmpty(element.GetPrefixOfNamespace(Avalonia))
                    ? Avalonia + name : XName.Get(name), text);
            else
                attribute.Value = text;
        }
        if (transforms.HasElements)
        {
            var section = Avalonia + (element.Name.LocalName + ".RenderTransform");
            element.Attribute("RenderTransform")?.Remove();
            element.Element(section)?.Remove();
            var ordered = new XElement(Avalonia + "TransformGroup",
                new[] { "ScaleTransform", "RotateTransform", "TranslateTransform" }
                    .Select(name => transforms.Element(Avalonia + name)));
            element.AddFirst(new XElement(section, ordered));
        }
    }
}
