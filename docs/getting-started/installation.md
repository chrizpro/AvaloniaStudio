# Installation & Setup

## Requirements

- **JetBrains Rider** `2025.3` or newer (`sinceBuild = 253`).
- **.NET 8 Runtime** installed and available on `PATH` (used to run the bundled headless Avalonia previewer).
- **Supported platforms**:
  - Windows (`win-x64`)
  - macOS Apple Silicon (`osx-arm64`)
  - Linux (`linux-x64`)

## Installing from a Release ZIP

1. Download the platform-matching plugin archive (`AvaloniaStudio-<version>-<rid>.zip`) from the GitHub Releases page.
2. Open JetBrains Rider and go to **Settings / Preferences → Plugins**.
3. Click the gear icon (**⚙**) and choose **Install Plugin from Disk…**.
4. Select the downloaded `.zip` file and restart Rider when prompted.

## Building from Source

To build a plugin archive locally (requires a non-Microsoft JDK 17+ and .NET 8 SDK):

```bash
# Build for your current host OS/architecture
./gradlew buildPlugin

# Or target a specific platform RID
./gradlew buildPlugin -PpreviewerRid=win-x64
./gradlew buildPlugin -PpreviewerRid=osx-arm64
./gradlew buildPlugin -PpreviewerRid=linux-x64
```

The installable plugin archive is written to:

```text
build/distributions/AvaloniaStudio-<version>-<rid>.zip
```

To launch a sandboxed Rider instance with the plugin preloaded for testing:

```bash
./gradlew runIde
```

## Opening Your First View

1. Open an Avalonia solution (`.sln`) or C# project (`.csproj`) in Rider.
   - To try all designer features immediately, open `samples/AvaloniaStudio.Sample.csproj` from the repository.
2. Build the project once if your views use custom `UserControl`s, `Design.DataContext` classes, or compiled bindings.
3. Open any `.axaml` or `.paml` file from the **Explorer** tool window.
4. The file opens in **Split** mode with the live WYSIWYG canvas alongside your AXAML source editor. On first launch, AvaloniaStudio also opens its docked **Avalonia Controls**, **Avalonia Properties**, and **Avalonia Timeline** tool windows.

::: warning Open files inside a project, not LightEdit
Opening a standalone `.axaml` file directly from the command line (`rider64.exe file.axaml`) opens Rider in **LightEdit** mode, which does not load custom `FileEditorProvider` tabs. Always open the containing `.csproj` or `.sln`.
:::

## Creating a New Avalonia View

AvaloniaStudio adds a dedicated view template to Rider's **New** menu inside any C# project directory:

1. Right-click a folder inside your C# project in the **Explorer** tool window.
2. Choose **New → Avalonia View**.
3. Fill in:
   - **Type**: `Window` or `UserControl`
   - **Name**: a valid C# class name (e.g., `ProfileCard`)
   - **C# namespace**: defaults to the owning `.csproj` name; edit as needed
4. Click **OK**.

AvaloniaStudio creates both `<Name>.axaml` (initialized with a `<Grid />` root) and `<Name>.axaml.cs` (partial class calling `AvaloniaXamlLoader.Load(this)`), then opens the new AXAML file directly in the designer.
