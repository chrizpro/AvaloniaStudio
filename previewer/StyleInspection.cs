using System.Reflection;
using System.Xml.Linq;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Diagnostics;
using Avalonia.Styling;



namespace AvaloniaStudio.Previewer;



public sealed record StyleCandidate(string Source, string Priority, string Value, bool Wins);
public sealed record InspectorProperty(string Name, string Owner, string Type, string Value, string? Editor, string[] Choices);
public sealed record StyleInspection(Dictionary<string, string> Values, string[] Bindings,
    Dictionary<string, StyleCandidate[]> Candidates, InspectorProperty[] Properties)
{
    internal static Type? ResolveType(XAttribute declaration, Assembly? local)
    {
        var parts = declaration.Value.Split(':');
        if (parts.Length != 2 || declaration.Parent?.GetNamespaceOfPrefix(parts[0]) is not { } ns) return null;
        return ResolveType(ns.NamespaceName, parts[1], local);
    }

    internal static Type? ResolveType(string uri, string typeName, Assembly? local)
    {
        var prefix = uri.StartsWith("using:") ? "using:" : "clr-namespace:";
        if (!uri.StartsWith(prefix)) return null;
        var segments = uri[prefix.Length..].Split(';');
        var name = segments[0] + "." + typeName;
        var assembly = segments.Skip(1).FirstOrDefault(s => s.StartsWith("assembly="));
        if (assembly != null) {
            try { return Assembly.Load(new AssemblyName(assembly[9..])).GetType(name); }
            catch (FileNotFoundException) { return null; }
        }
        return local?.GetType(name);
    }


    // The runtime exposes this diagnostic, but the reference assembly omits it.
    private static readonly PropertyInfo? AppliedFrames = typeof(ValueStoreDiagnostic).GetProperty("AppliedFrames");
    private static object? ReadFrame(IValueFrameDiagnostic frame, string name) =>
        typeof(IValueFrameDiagnostic).GetProperty(name)?.GetValue(frame);

    private static string Text(object? value) =>
        value is IFormattable f ? f.ToString(null, System.Globalization.CultureInfo.InvariantCulture) :
        value?.ToString() ?? "(null)";

    private static string Source(object? source, string priority) => source switch
    {
        ControlTheme => "Control theme",
        Style style => "Style " + style.Selector,
        _ => priority switch { "Unset" => "Default", "LocalValue" => "Local", _ => priority }
    };

    private static InspectorProperty Property(string name, string owner, Type type, string value, bool writable)
    {
        var underlying = Nullable.GetUnderlyingType(type) ?? type;
        var editor = !writable ? null : underlying == typeof(string) ? "Text" :
            underlying == typeof(bool) ? "Boolean" :
            underlying == typeof(int) ? "Integer" :
            underlying == typeof(double) || underlying == typeof(float) || underlying == typeof(decimal) ? "Number" :
            underlying == typeof(Thickness) ? "Thickness" :
            underlying == typeof(global::Avalonia.Media.Color) || typeof(global::Avalonia.Media.IBrush).IsAssignableFrom(underlying)
                ? "Brush" :
            underlying.IsEnum && !underlying.IsDefined(typeof(FlagsAttribute), false) ? "Enum" : null;
        return new(name, owner, type.Name, value, editor, editor == "Enum" ? Enum.GetNames(underlying) : []);
    }

    internal static StyleInspection Read(Control control, Type? declared, IEnumerable<(string Name, Visual? Visual)> named)
    {
        var values = new Dictionary<string, string>();
        var candidates = new Dictionary<string, StyleCandidate[]>();
        var properties = new List<InspectorProperty>();
        var clr = control.GetType().GetProperties().Where(p => p.GetIndexParameters().Length == 0)
            .DistinctBy(p => p.Name).ToDictionary(p => p.Name);
        var diagnosticFrames = AppliedFrames?.GetValue(control.GetValueStoreDiagnostic()) as IEnumerable<IValueFrameDiagnostic> ?? [];
        var frames = diagnosticFrames.Reverse().Where(f => ReadFrame(f, "IsActive") is true)
            .SelectMany(frame => {
                var source = ReadFrame(frame, "Source");
                var priority = ReadFrame(frame, "Priority");
                var entries = ReadFrame(frame, "Values") as System.Collections.IEnumerable ?? Array.Empty<object>();
                return entries.Cast<object>().Select(entry =>
                    (Property: entry.GetType().GetProperty("Property")?.GetValue(entry), Source: source, Priority: priority,
                     Value: entry.GetType().GetProperty("Value")?.GetValue(entry)));
            }).ToLookup(x => x.Property);
        foreach (var prop in AvaloniaPropertyRegistry.Instance.GetRegistered(control)
            .Concat(AvaloniaPropertyRegistry.Instance.GetRegisteredAttached(control.GetType())).Distinct())
        {
            var diagnostic = control.GetDiagnostic(prop);
            var key = prop.IsAttached ? $"{prop.OwnerType.Name}.{prop.Name}" : prop.Name;
            var matched = frames[prop].ToArray();
            var winner = diagnostic.IsOverriddenCurrentValue ? -1 :
                Array.FindIndex(matched, f => Equals(f.Priority, diagnostic.Priority) &&
                    (Equals(f.Value, diagnostic.Value) || Text(f.Value) == Text(diagnostic.Value)));
            var priority = diagnostic.Priority.ToString();
            var origin = diagnostic.IsOverriddenCurrentValue ? "Current value" :
                winner >= 0 ? Source(matched[winner].Source, priority) : Source(null, priority);
            var value = Text(diagnostic.Value);
            values[key] = $"{origin} · {value}";
            var rows = matched.Select((entry, index) => new StyleCandidate(
                Source(entry.Source, entry.Priority?.ToString() ?? ""), entry.Priority?.ToString() ?? "",
                Text(entry.Value), index == winner)).ToList();
            if (winner < 0) rows.Insert(0, new StyleCandidate(origin, priority, value, true));
            candidates[key] = rows.ToArray();
            var writable = !prop.IsReadOnly && (prop.IsAttached && prop.OwnerType.Name is "Grid" or "Canvas" or "DockPanel" ||
                !prop.IsAttached && clr.GetValueOrDefault(prop.Name)?.SetMethod?.IsPublic == true);
            properties.Add(Property(key, prop.OwnerType.Name, prop.PropertyType, value, writable));
        }
        foreach (var prop in clr.Values.Where(p => p.GetMethod?.IsPublic == true &&
                 !properties.Any(existing => existing.Name == p.Name)))
        {
            // Read additional CLR properties only when the type has a simple AXAML representation.
            var info = Property(prop.Name, prop.DeclaringType!.Name, prop.PropertyType, "", prop.SetMethod?.IsPublic == true);
            if (info.Editor != null)
                try { info = info with { Value = Text(prop.GetValue(control)) }; }
                catch (TargetInvocationException) { continue; }
            properties.Add(info);
        }
        var bindings = new SortedSet<string>();
        var type = declared ?? control.DataContext?.GetType();
        if (type != null)
            foreach (var prop in type.GetProperties(BindingFlags.Public | BindingFlags.Instance)
                .Where(p => p.CanRead && p.GetIndexParameters().Length == 0))
                bindings.Add("{" + (declared != null ? "CompiledBinding " : "ReflectionBinding ") + prop.Name + "}");
        foreach (var (name, visual) in named)
            if (visual != null)
                foreach (var prop in AvaloniaPropertyRegistry.Instance.GetRegistered(visual))
                    bindings.Add("{Binding " + prop.Name + ", ElementName=" + name + "}");
        return new(values, bindings.ToArray(), candidates, properties.DistinctBy(p => p.Name).ToArray());
    }
}

