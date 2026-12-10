using System.Xml.Linq;
using Avalonia.Controls;
using Avalonia.Media;

namespace AvaloniaStudio.Previewer;

public sealed record DesignEvent(string Name, string Parameters, string CsharpParameters);
public sealed record DesignBrush(string Name, string Owner);

internal static class PreviewMarkup
{
    private static readonly XNamespace Avalonia = "https://github.com/avaloniaui";
    private static readonly XNamespace Xaml = "http://schemas.microsoft.com/winfx/2006/xaml";
    private static readonly XName Class = Xaml + "Class";
    private static readonly Dictionary<string, Type> ControlTypes = typeof(Control).Assembly.GetExportedTypes()
        .Where(type => typeof(Control).IsAssignableFrom(type) &&
            type.Namespace?.StartsWith("Avalonia.Controls", StringComparison.Ordinal) == true)
        .GroupBy(type => type.Name).ToDictionary(group => group.Key, group => group.First());
    private static readonly HashSet<string> BrushNames = ["Background", "Foreground", "BorderBrush", "Fill", "Stroke"];
    private static readonly Dictionary<string, DesignBrush[]> ControlBrushes = ControlTypes.ToDictionary(
        pair => pair.Key, pair => pair.Value.GetProperties()
            .Where(property => property.CanWrite && BrushNames.Contains(property.Name) &&
                typeof(IBrush).IsAssignableFrom(property.PropertyType))
            .GroupBy(property => property.Name).Select(group => group.First())
            .Select(property => new DesignBrush(property.Name, property.DeclaringType!.Name)).ToArray());
    private static readonly Dictionary<string, DesignEvent[]> ControlEvents = ControlTypes.ToDictionary(pair => pair.Key,
        pair => pair.Value.GetEvents()
            .Where(item => item.EventHandlerType?.GetMethod("Invoke")?.ReturnType == typeof(void))
            .GroupBy(item => item.Name).Select(items =>
            {
                var item = items.First();
                var parameters = item.EventHandlerType!.GetMethod("Invoke")!.GetParameters();
                return new DesignEvent(item.Name, string.Join(", ", parameters.Select(parameter =>
                    (parameter.ParameterType == typeof(object) ? "object?" : parameter.ParameterType.Name) +
                    " " + parameter.Name)), string.Join(", ", parameters.Select((parameter, index) =>
                    CsharpType(parameter.ParameterType) + " " +
                    (index == 0 && parameter.ParameterType == typeof(object) ? "sender" :
                        index == 1 && parameters.Length == 2 ? "e" : "arg" + index))));
            }).OrderBy(item => item.Name).ToArray());

    public static string[] PaletteControls() => ControlTypes.Values.Where(type =>
        !type.IsAbstract && !type.ContainsGenericParameters &&
        type.GetConstructor(Type.EmptyTypes) != null &&
        !typeof(TopLevel).IsAssignableFrom(type) &&
        !type.IsDefined(typeof(ObsoleteAttribute), false))
        .Select(type => type.Name).OrderBy(name => name, StringComparer.Ordinal).ToArray();

    public static string? CodeBehind(XDocument document) => (string?)document.Root?.Attribute(Class);

    public static bool IsControl(XElement element) =>
        element.Name.Namespace == Avalonia && ControlEvents.ContainsKey(element.Name.LocalName);

    public static Type? ControlType(XElement element) =>
        element.Name.Namespace == Avalonia ? ControlTypes.GetValueOrDefault(element.Name.LocalName) : null;

    public static DesignBrush[] Brushes(XElement element) =>
        element.Name.Namespace == Avalonia ? ControlBrushes.GetValueOrDefault(element.Name.LocalName) ?? [] : [];

    private static string CsharpType(Type type)
    {
        if (type == typeof(object))
            return "object?";
        if (type.IsArray)
            return CsharpType(type.GetElementType()!) + "[" + new string(',', type.GetArrayRank() - 1) + "]";
        if (type.IsGenericType)
            return "global::" + type.GetGenericTypeDefinition().FullName!.Split('`')[0].Replace('+', '.') +
                "<" + string.Join(", ", type.GetGenericArguments().Select(CsharpType)) + ">";
        return "global::" + (type.FullName ?? type.Name).Replace('+', '.');
    }

    public static DesignEvent[] Events(XElement element) => element.Name.Namespace == Avalonia
        ? ControlEvents.GetValueOrDefault(element.Name.LocalName) ?? []
        : [];

    public static string ForPreview(XDocument document)
    {
        foreach (var style in document.Descendants().Where(TimelineMarkup.IsGeneratedStyle).ToArray())
            style.Remove();
        foreach (var element in document.Descendants())
        {
            element.Attribute(Class)?.Remove();
            element.Attribute(Xaml + "DataType")?.Remove();
            element.Attribute(Xaml + "CompileBindings")?.SetValue("False");
            foreach (var item in Events(element))
                element.Attribute(item.Name)?.Remove();
            // Evaluate compiled bindings against the design instance without changing the source.
            foreach (var attribute in element.Attributes())
            {
                const string compiled = "{CompiledBinding";
                var value = attribute.Value;
                if (value.StartsWith(compiled, StringComparison.Ordinal) && value.Length > compiled.Length &&
                    (char.IsWhiteSpace(value[compiled.Length]) || value[compiled.Length] == '}'))
                    attribute.Value = "{ReflectionBinding" + value[compiled.Length..];
            }
        }
        return document.ToString(SaveOptions.DisableFormatting);
    }
}
