using System.Xml;
using System.Xml.Linq;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Markup.Xaml;
using Avalonia.Styling;
using Avalonia.Themes.Fluent;

namespace AvaloniaStudio.Previewer;

/// <summary>Loads declarative project styling without constructing the project's Application class.</summary>
internal sealed class ProjectStyles
{
    private static readonly XNamespace Avalonia = "https://github.com/avaloniaui";
    private static Application? _appliedApplication;
    private static string? _appliedProject;
    private static Dictionary<string, (DateTime Updated, long Size)> _watched = [];
    private readonly string _root;
    private readonly string _assembly;
    private readonly HashSet<string> _includes;
    private readonly Dictionary<string, (DateTime Updated, long Size)> _files = [];
    private int _filesRead;

    private ProjectStyles(string projectFile)
    {
        var fullPath = Path.GetFullPath(projectFile);
        _root = Path.GetDirectoryName(fullPath)!;
        _assembly = XDocument.Load(fullPath).Descendants().FirstOrDefault(element =>
            element.Name.LocalName == "AssemblyName" && element.Parent?.Attribute("Condition") == null &&
            element.Attribute("Condition") == null)?.Value.Trim() ?? Path.GetFileNameWithoutExtension(fullPath);
        if (string.IsNullOrWhiteSpace(_assembly) || _assembly.Contains('$'))
            _assembly = Path.GetFileNameWithoutExtension(fullPath);
        _includes = new HashSet<string>(OperatingSystem.IsWindows() ? StringComparer.OrdinalIgnoreCase : StringComparer.Ordinal);
    }

    public static bool Apply(string? projectFile)
    {
        var application = Application.Current!;
        if (ReferenceEquals(_appliedApplication, application) && projectFile == _appliedProject &&
            _watched.All(file => Stamp(file.Key) == file.Value))
            return false;
        _appliedApplication = null;
        application.Styles.Clear();
        application.Resources = new ResourceDictionary();
        application.RequestedThemeVariant = ThemeVariant.Light;
        var appPath = projectFile == null ? null : Path.Combine(Path.GetDirectoryName(projectFile)!, "App.axaml");
        if (appPath == null || !File.Exists(appPath))
        {
            application.Styles.Add(new FluentTheme());
            _watched = appPath == null ? [] : new Dictionary<string, (DateTime Updated, long Size)> { [appPath] = Stamp(appPath) };
            _appliedProject = projectFile;
            _appliedApplication = application;
            return true;
        }
        var loader = new ProjectStyles(projectFile!);
        var path = appPath;
        var app = loader.Read(path);
        if (app.Name != Avalonia + "Application")
            throw new InvalidDataException("App.axaml must have an Application root to import its styles.");
        var resourceSection = app.Element(Avalonia + "Application.Resources");
        var styleSection = app.Element(Avalonia + "Application.Styles");
        var styles = new XElement(Avalonia + "Styles", app.Attributes().Where(a => a.IsNamespaceDeclaration),
            styleSection?.Elements().Select(element => new XElement(element)));
        loader.InlineLocalIncludes(styles, path, 0);
        NormalizeNamespaces(styles);
        if (!styles.Descendants().Any(element => element.Name == Avalonia + "FluentTheme"))
            application.Styles.Add(new FluentTheme());
        if (resourceSection != null)
        {
            var dictionary = resourceSection.Elements().SingleOrDefault(element => element.Name == Avalonia + "ResourceDictionary");
            var resources = dictionary == null ? new XElement(Avalonia + "ResourceDictionary", resourceSection.Elements())
                : new XElement(dictionary);
            foreach (var declaration in app.Attributes().Where(a => a.IsNamespaceDeclaration && resources.Attribute(a.Name) == null))
                resources.Add(new XAttribute(declaration));
            loader.InlineLocalIncludes(resources, path, 0);
            NormalizeNamespaces(resources);
            application.Resources = AvaloniaRuntimeXamlLoader.Parse<ResourceDictionary>(PreviewMarkup.ForPreview(new XDocument(resources)));
        }
        if (styles.HasElements)
            application.Styles.Add(AvaloniaRuntimeXamlLoader.Parse<Styles>(PreviewMarkup.ForPreview(new XDocument(styles))));
        application.RequestedThemeVariant = (string?)app.Attribute("RequestedThemeVariant") switch
        {
            "Dark" => ThemeVariant.Dark,
            "Light" => ThemeVariant.Light,
            _ => ThemeVariant.Default,
        };
        loader._files[projectFile!] = Stamp(projectFile!);
        _watched = loader._files;
        _appliedProject = projectFile;
        _appliedApplication = application;
        return true;
    }

    public static void ExpandView(XDocument document, string? projectFile, string? viewFile)
    {
        if (projectFile == null || viewFile == null || document.Root is not { } root ||
            !root.Descendants().Any(e => e.Name == Avalonia + "StyleInclude" || e.Name == Avalonia + "ResourceInclude"))
            return;
        var loader = new ProjectStyles(projectFile);
        loader.InlineLocalIncludes(root, viewFile, 0);
        NormalizeNamespaces(root);
    }

    private XElement Read(string path)
    {
        if (++_filesRead > 100)
            throw new InvalidDataException("The preview supports up to 100 project style files.");
        using var stream = File.OpenRead(path);
        using var xml = XmlReader.Create(stream, new XmlReaderSettings { MaxCharactersInDocument = 2_000_000 });
        _files[path] = Stamp(path);
        return XElement.Load(xml, LoadOptions.PreserveWhitespace);
    }

    private static (DateTime Updated, long Size) Stamp(string path)
    {
        var file = new FileInfo(path);
        return file.Exists ? (file.LastWriteTimeUtc, file.Length) : (DateTime.MinValue, -1);
    }

    private static void NormalizeNamespaces(XElement root)
    {
        foreach (var declaration in root.Descendants().Attributes().Where(attribute => attribute.IsNamespaceDeclaration).ToArray())
        {
            var existing = root.Attribute(declaration.Name);
            if (existing == null)
                root.Add(new XAttribute(declaration));
            else if (existing.Value != declaration.Value)
                throw new InvalidDataException($"Project styles reuse the namespace prefix '{declaration.Name.LocalName}' for different types.");
            declaration.Remove();
        }
    }

    private void InlineLocalIncludes(XElement root, string owner, int depth)
    {
        if (depth > 20)
            throw new InvalidDataException("Project styles contain too many nested includes.");
        foreach (var include in root.Descendants().Where(element =>
            element.Name == Avalonia + "StyleInclude" || element.Name == Avalonia + "ResourceInclude").ToArray())
        {
            var source = (string?)include.Attribute("Source");
            if (string.IsNullOrWhiteSpace(source) || source.StartsWith('{'))
                continue;
            if (!source.StartsWith('/') && Uri.TryCreate(source, UriKind.Absolute, out var uri))
            {
                if (uri.Scheme != "avares" || !uri.Host.Equals(_assembly, StringComparison.OrdinalIgnoreCase))
                    continue; // The Avalonia loader can still resolve built-in assembly resources.
                source = Uri.UnescapeDataString(uri.AbsolutePath);
            }
            var path = source.StartsWith('/') ?
                Path.GetFullPath(Path.Combine(_root, Uri.UnescapeDataString(source.TrimStart('/')))) :
                Path.GetFullPath(Path.Combine(Path.GetDirectoryName(owner)!, Uri.UnescapeDataString(source)));
            var relative = Path.GetRelativePath(_root, path);
            if (Path.IsPathRooted(relative) || relative == ".." || relative.StartsWith(".." + Path.DirectorySeparatorChar) ||
                !Path.GetExtension(path).Equals(".axaml", StringComparison.OrdinalIgnoreCase))
                throw new InvalidDataException($"Style include '{source}' must be an AXAML file inside the project.");
            var entry = _root;
            foreach (var part in relative.Split(Path.DirectorySeparatorChar))
            {
                entry = Path.Combine(entry, part);
                if (File.GetAttributes(entry).HasFlag(FileAttributes.ReparsePoint))
                    throw new InvalidDataException($"Style include '{source}' refers to a linked path.");
            }
            if (!_includes.Add(path))
                throw new InvalidDataException($"Project styles contain a circular reference to '{source}'.");
            try
            {
                var replacement = Read(path);
                InlineLocalIncludes(replacement, path, depth + 1);
                include.ReplaceWith(replacement);
            }
            finally
            {
                _includes.Remove(path);
            }
        }
    }
}
