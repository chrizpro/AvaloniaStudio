using System;
using Avalonia;
using Avalonia.Controls.ApplicationLifetimes;
using Avalonia.Themes.Fluent;

namespace AvaloniaStudio.Sample;

internal static class Program
{
    [STAThread]
    private static void Main(string[] args) => AppBuilder.Configure<SampleApp>()
        .UsePlatformDetect()
        .StartWithClassicDesktopLifetime(args);
}

public sealed class SampleApp : Application
{
    public override void Initialize() => Styles.Add(new FluentTheme());

    public override void OnFrameworkInitializationCompleted()
    {
        if (ApplicationLifetime is IClassicDesktopStyleApplicationLifetime desktop)
            desktop.MainWindow = new MainWindow();
        base.OnFrameworkInitializationCompleted();
    }
}
