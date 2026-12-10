using System.Reflection;
using System.Runtime.Loader;
using System.Xml.Linq;

namespace AvaloniaStudio.Previewer;

// Each editor owns a preview process. Resolve project types there and leave build outputs writable.
internal sealed class ProjectAssembly
{
    private Assembly? _assembly;
    private string? _project;

    public Assembly? Find(string? project)
    {
        if (project == null || !File.Exists(project)) return null;
        if (_assembly != null && project == _project) return _assembly;
        var bin = Path.Combine(Path.GetDirectoryName(project)!, "bin");
        if (!Directory.Exists(bin)) return null;
        var name = XDocument.Load(project).Descendants("AssemblyName")
            .FirstOrDefault(e => e.Attribute("Condition") == null && e.Parent?.Attribute("Condition") == null)?.Value.Trim();
        if (string.IsNullOrWhiteSpace(name) || name.Contains('$')) name = Path.GetFileNameWithoutExtension(project);
        var path = Directory.EnumerateFiles(bin, name + ".deps.json", SearchOption.AllDirectories)
            .Select(file => Path.Combine(Path.GetDirectoryName(file)!, name + ".dll"))
            .Where(File.Exists).OrderByDescending(File.GetLastWriteTimeUtc).FirstOrDefault();
        if (path == null) return null;

        var resolver = new AssemblyDependencyResolver(path);
        var context = AssemblyLoadContext.Default;
        Assembly? Resolve(AssemblyLoadContext loader, AssemblyName dependency)
        {
            var file = resolver.ResolveAssemblyToPath(dependency);
            if (file == null) return null;
            using var stream = File.OpenRead(file);
            return loader.LoadFromStream(stream);
        }
        context.Resolving += Resolve;
        try
        {
            using var stream = File.OpenRead(path);
            _assembly = context.LoadFromStream(stream);
            _project = project;
            return _assembly;
        }
        catch
        {
            context.Resolving -= Resolve;
            throw;
        }
    }
}
