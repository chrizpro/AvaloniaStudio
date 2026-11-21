# AvaloniaStudio

A JetBrains Rider plugin that renders a live WYSIWYG preview of Avalonia
AXAML files in a "Design" file-editor tab. Rendering is done by a real
headless Avalonia process (Skia), streamed to the plugin as PNG frames.

## Layout

- `src/main/kotlin/com/avaloniastudio/` — IntelliJ plugin (Kotlin).
  - `AvaloniaDesignEditorProvider` / `AvaloniaDesignEditor` — the Design tab on `.axaml`/`.paml` files.
  - `preview/` — TCP protocol, host-process lifecycle, on-disk extraction of the bundled previewer.
  - `ui/DesignSurfacePanel` — canvas that paints frames.
- `previewer/` — .NET 8 console app (`AvaloniaStudio.Previewer`).
  Headless Avalonia (`UseHeadless(UseHeadlessDrawing=false)` + `UseSkia()`),
  parses AXAML via `AvaloniaRuntimeXamlLoader`, renders via
  `CaptureRenderedFrame()` → PNG.
- `samples/` — AXAML files for manual testing.

## Protocol

TCP on 127.0.0.1, ephemeral port. Host prints `PORT:<n>` on stdout at startup.
Messages: `[u32 LE headerLen][UTF-8 JSON header][payload?]`.
Client→host: `render {seq,xaml,width,height,scale}`, `ping`, `shutdown`.
Host→client: `ready`, `frame {seq,width,height,payloadLength}`+PNG, `error {seq,message,detail}`, `fatal`.
`preview/PreviewProtocol.kt` mirrors `previewer/Protocol.cs` — keep in sync.

## Build

- `./gradlew buildPlugin` — builds plugin + publishes previewer into the jar → `build/distributions/AvaloniaStudio-<ver>.zip`.
- `./gradlew runIde` — launches a sandboxed Rider 2025.3 with the plugin.
- `dotnet build previewer -c Release` — build host alone.
- `dotnet publish previewer -c Release -r win-x64 --self-contained false` — what Gradle runs; RID-specific to avoid ~550 MB of all-OS native libs. Revisit when supporting macOS/Linux.

## Testing

- The plugin is installed into the user's active IDE: build `RD-263.7307.258`
  ("Rider 2026.3" config, Toolbox install at `C:\Rider 2025.3\JetBrains Rider 2025.3.0.3`),
  at `%APPDATA%\JetBrains\Rider2026.3\plugins\AvaloniaStudio`. It loads cleanly
  (verified in `Local\JetBrains\Rider2026.3\log\idea.log`).
- Opening a single `.axaml` file via `rider64.exe <file>` uses **LightEdit**,
  which does NOT invoke `fileEditorProvider`s — the Design tab only appears
  for files inside a real project. Test by opening `samples/Gallery.axaml`
  inside the project, or any `.axaml` in a real Avalonia project.
- After installing a new build, restart Rider and check
  `Local\JetBrains\Rider2026.3\log\idea.log` for `com.avaloniastudio` entries.
- Diagnostic: the previewer extracts to
  `%LOCALAPPDATA%\JetBrains\Rider2026.3\avalonia-studio\previewer\<version>\`
  and spawns `dotnet AvaloniaStudio.Previewer.dll` per open Design tab.

## Gotchas

- `gradle.properties` sets `org.gradle.java.home` to a local Corretto 17 because
  the IntelliJ Platform Gradle Plugin's `instrumentCode` fails on Microsoft JDK
  builds (`<JDK>\Packages does not exist`, IJGP issue). If the JDK path differs,
  point it at any non-Microsoft JDK 17+.
- IJGP 2.20.x requires Gradle 9+; wrapper is 9.2.0.
- Plugin targets Rider 2025.3+ (`sinceBuild=253`); `useInstaller` Rider verification
  is unsupported — `verifyPlugin` pulls a second IDE dist.
- The host renders non-`Window` XAML roots wrapped in a chromeless window on a
  white/light design surface (headless has no transparency — it renders opaque).
- `x:Class` attributes are stripped before runtime parsing.
