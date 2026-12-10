using Avalonia.Controls;
using Avalonia.Markup.Xaml;

namespace AvaloniaStudio.Sample;

public partial class Sample2 : Window
{
    public Sample2()
    {
        AvaloniaXamlLoader.Load(this);
    }

    private void MyMethod(object? sender, global::Avalonia.Interactivity.RoutedEventArgs e)
    {
    }
}
