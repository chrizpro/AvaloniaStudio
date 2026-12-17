# Troubleshooting & Limitations

## Common Issues

### The Design / Split tab does not appear

- **LightEdit mode**: Opening a standalone `.axaml` file via `rider64.exe file.axaml` launches Rider in LightEdit mode, which does not load custom `FileEditorProvider` tabs. Open the owning `.sln` or `.csproj` instead.
- **File extension**: AvaloniaStudio attaches to `.axaml` and `.paml` files inside a Rider project.

### Preview is stuck on "Starting preview…" or stops updating

1. Click **Refresh** on the editor toolbar to force a reload.
2. If the headless previewer process has crashed or become unresponsive, click **Tools → Restart Preview**.
3. Confirm that a **.NET 8 runtime** (`dotnet`) is installed and available on your `PATH`.
4. Check Rider's log (`idea.log`) for `com.avaloniastudio` entries:
   - On Windows: `%LOCALAPPDATA%\JetBrains\Rider<version>\log\idea.log`
   - Extracted previewer binaries live under `%LOCALAPPDATA%\JetBrains\Rider<version>\avalonia-studio\previewer\<plugin-version>\` (or the equivalent JetBrains system cache directory on macOS/Linux).

### Canvas editing is locked / preview appears stale

While your AXAML contains a syntax error or while a new render frame is still in flight, the canvas marks the previous image as stale and blocks visual edits to prevent applying stale offsets. Fix the AXAML error reported in the status bar and the canvas unlocks automatically once the next valid frame arrives.

### Custom `UserControl`s or `Design.DataContext` types don't render

- **Build your project first**: The previewer loads compiled types from your project's build output. After creating a new `UserControl` or ViewModel class, build the `.csproj` in Rider, then click **Refresh** (and expand **Custom** in **Avalonia Controls**).

### Cannot edit a property visually or drag a control

- Properties bound with `{Binding ...}`, `{DynamicResource ...}`, or complex property-element XML are intentionally protected from accidental overwrite by drag gestures. Use **Set Binding… / Edit Binding…**, **Reset Local Value**, or edit directly in the AXAML pane in **Split** mode.

## Known Previewer Limitations

- **Theme fallback**: When no project `App.axaml` is present, the previewer falls back to Avalonia's `FluentTheme`.
- **Non-`Window` roots**: `UserControl` and other non-`Window` roots render inside a chromeless host window on an opaque light design surface (headless Skia frames do not render window transparency).
- **`x:Class` stripping**: Runtime preview parsing strips `x:Class` before loading the view; code-behind logic in `App.axaml.cs` or custom view constructors does not run automatically unless provided via design-time data (`Design.DataContext`) or compiled project controls.
- **Packaged project assets**: Declarative `App.axaml` styles and local AXAML includes are supported; packaged project images/fonts and custom application startup code may require explicit preview support.
- **SVG & Figma scope**: SVG import focuses on vector paths, basic shapes, groups, transforms, and solid paints (no gradients, `<text>`, filters, or CSS stylesheets). Figma import maps a single REST API node response and reports unsupported effects or layer types in the import notes before insertion.
- **Platform verification**: Release archives are built for `win-x64`, `osx-arm64`, and `linux-x64` (each requiring a matching .NET 8 runtime). Windows is the primary live-verified platform; macOS and Linux builds are supported via platform RID packaging.
