using System.Globalization;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Media;

namespace AvaloniaStudio.Previewer;

public sealed record TimelineProperty(string Attribute, string Owner, string Type, string? Kind, string? Initial, string? Reason);

internal static class TimelineProperties
{
    private static readonly CultureInfo Culture = CultureInfo.InvariantCulture;

    public static Dictionary<string, AvaloniaProperty> Registered(Type type)
    {
        var registry = AvaloniaPropertyRegistry.Instance;
        var properties = registry.GetRegistered(type).Concat(registry.GetRegisteredAttached(type))
            .Where(property => property != DesignMarker.IdProperty)
            .Concat([Canvas.LeftProperty, Canvas.TopProperty, Canvas.RightProperty, Canvas.BottomProperty,
                Grid.RowProperty, Grid.ColumnProperty, Grid.RowSpanProperty, Grid.ColumnSpanProperty, DockPanel.DockProperty,
                TranslateTransform.XProperty, TranslateTransform.YProperty, RotateTransform.AngleProperty,
                ScaleTransform.ScaleXProperty, ScaleTransform.ScaleYProperty]);
        return properties.Distinct().GroupBy(Name).ToDictionary(group => group.Key, group => group.First());
    }

    public static TimelineProperty[] Describe(Visual visual, string? parent, HashSet<string> tracked)
    {
        return Registered(visual.GetType()).OrderBy(pair => pair.Key).Select(pair =>
        {
            var (name, property) = pair;
            var kind = Kind(property);
            var reason = property.IsReadOnly ? "Read-only property"
                : property.IsDirect ? "Direct property cannot be animated by a style"
                : kind == null ? "Timeline has no editor for this value type"
                : !tracked.Contains(name) && property.IsAttached &&
                    property.OwnerType.Name is "Canvas" or "Grid" or "DockPanel" && parent != property.OwnerType.Name
                    ? $"Requires a {property.OwnerType.Name} parent" : null;
            var transformChannel = IsTransformChannel(property);
            var value = reason == null && !transformChannel ? Format(visual.GetValue(property)) : null;
            if (reason == null && value == null)
            {
                value = name switch
                {
                    "ScaleTransform.ScaleX" or "ScaleTransform.ScaleY" => "1",
                    _ when transformChannel => "0",
                    "Width" => visual.Bounds.Width.ToString(Culture),
                    "Height" => visual.Bounds.Height.ToString(Culture),
                    "Canvas.Left" or "Canvas.Top" or "Canvas.Right" or "Canvas.Bottom" => "0",
                    _ => null
                };
            }
            return new TimelineProperty(name, property.OwnerType.Name, property.PropertyType.Name,
                kind, value, reason);
        }).ToArray();
    }

    public static string? Kind(AvaloniaProperty property)
    {
        var type = property.PropertyType;
        if (type == typeof(double) || type == typeof(float)) return "number";
        if (type == typeof(int) || type == typeof(short) || type == typeof(byte) ||
            type == typeof(ushort) || type == typeof(uint)) return "integer";
        if (type == typeof(bool)) return "boolean";
        if (type == typeof(Color) || type == typeof(IBrush) || type == typeof(ISolidColorBrush)) return "color";
        if (type == typeof(Thickness) || type == typeof(CornerRadius)) return "edges";
        if (type == typeof(Point) || type == typeof(Size) || type == typeof(Vector)) return "pair";
        if (type == typeof(Rect)) return "rect";
        return null;
    }

    public static string? Normalize(AvaloniaProperty property, string text)
    {
        var type = property.PropertyType;
        try
        {
            object parsed;
            if (type == typeof(Color)) parsed = Color.Parse(text);
            else if (type == typeof(IBrush) || type == typeof(ISolidColorBrush)) parsed = new SolidColorBrush(Color.Parse(text));
            else if (type == typeof(Thickness)) parsed = Thickness.Parse(text);
            else if (type == typeof(CornerRadius))
            {
                var values = text.Split(',').Select(part => double.Parse(part, Culture)).ToArray();
                if (values.Length == 1) parsed = new CornerRadius(values[0]);
                else if (values.Length == 4) parsed = new CornerRadius(values[0], values[1], values[2], values[3]);
                else return null;
            }
            else if (type == typeof(Point)) parsed = Point.Parse(text);
            else if (type == typeof(Vector)) parsed = Vector.Parse(text);
            else if (type == typeof(Size)) parsed = Size.Parse(text);
            else if (type == typeof(Rect)) parsed = Rect.Parse(text);
            else parsed = Convert.ChangeType(text, type, Culture);
            return property.IsValidValue(parsed) ? Format(parsed) : null;
        }
        catch (Exception error) when (error is FormatException or ArgumentException or OverflowException)
        {
            return null;
        }
    }

    public static bool IsTransformChannel(AvaloniaProperty property) =>
        property.OwnerType == typeof(TranslateTransform) || property.OwnerType == typeof(ScaleTransform) ||
        property.OwnerType == typeof(RotateTransform);

    private static string Name(AvaloniaProperty property) =>
        property.IsAttached || IsTransformChannel(property) ? $"{property.OwnerType.Name}.{property.Name}" : property.Name;

    private static string? Format(object? value) => value switch
    {
        null => null,
        double number when !double.IsFinite(number) => null,
        float number when !float.IsFinite(number) => null,
        Color color => ColorText(color),
        ISolidColorBrush brush => ColorText(brush.Color),
        IBrush => null,
        bool flag => flag ? "True" : "False",
        Thickness edges => Join(edges.Left, edges.Top, edges.Right, edges.Bottom),
        CornerRadius corners => Join(corners.TopLeft, corners.TopRight, corners.BottomRight, corners.BottomLeft),
        Point point => Join(point.X, point.Y),
        Vector vector => Join(vector.X, vector.Y),
        Size size => Join(size.Width, size.Height),
        Rect rect => Join(rect.X, rect.Y, rect.Width, rect.Height),
        IFormattable formattable => formattable.ToString(null, Culture),
        _ => value.ToString()
    };

    private static string Join(params double[] values) => string.Join(",", values.Select(value => value.ToString(Culture)));
    private static string ColorText(Color color) => $"#{color.A:X2}{color.R:X2}{color.G:X2}{color.B:X2}";
}
