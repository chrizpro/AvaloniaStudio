using Avalonia.Controls;
using Avalonia.Markup.Xaml;

namespace AvaloniaStudio.Sample;

public partial class DesignData : UserControl
{
    public DesignData() => AvaloniaXamlLoader.Load(this);
}

public sealed class DesignCatalog
{
    public string[] Products { get; } = ["Desk lamp", "Reading chair", "Bookshelf"];
}
