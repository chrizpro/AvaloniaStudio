using Avalonia.Controls;
using Avalonia.Interactivity;

namespace AvaloniaStudio.Sample;

public partial class NestedGrids : UserControl
{
    public NestedGrids() => InitializeComponent();

    private void OnButtonClick(object? sender, RoutedEventArgs e)
    {
        if (sender is Button button)
            button.Content = "Clicked";
    }

    private void OnTextChanged(object? sender, TextChangedEventArgs e)
    {
        if (sender is TextBox input)
            ToolTip.SetTip(input, $"${input.Text?.Length ?? 0} characters");
    }
}
