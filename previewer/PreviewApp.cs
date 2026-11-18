using Avalonia;
using Avalonia.Themes.Fluent;

namespace AvaloniaStudio.Previewer;

public sealed class PreviewApp : Application
{
    public override void Initialize()
    {
        Styles.Add(new FluentTheme());
    }
}
