# Handoff — AvaloniaStudio

## Layout, SVG and agent tools

- The Guides menu includes drag measurements and alignment guides. Hold Shift to snap. For batch alignment, select Canvas siblings in the Layout Tree and use **Tools → Align Selected Canvas Controls**.
- Use **New → Avalonia View** in a C# project directory to create a Window or UserControl with code-behind. Properties has search, Grid track sizes, and editors for literal ComboBox and ListBox items.
- Preview can load declarative project resources and local AXAML style includes. A stale frame is marked and locked from visual edits. Use **Tools → Restart Preview** after a host failure.
- Build with **buildPlugin** for the current platform or choose **-PpreviewerRid=win-x64**, **osx-arm64**, or **linux-x64**. The matching ZIP requires the .NET 8 runtime. Run **designerSmoke** for the non-UI checks.
- Open **samples/LayoutWorkflow.axaml** for a responsive form and three Canvas controls with different anchors. It exercises drag measurements, snapping, batch alignment, Grid tracks, item editors, and preview-only tabs.
- In **Avalonia Properties**, the **Layoutable** section edits alignment and the four edges of Margin and Padding. Padding appears on controls that support it. StackPanel and WrapPanel expose Orientation and Spacing. For a child of a Canvas, use the Canvas offsets and enter `Auto` to clear one.
- Right-click a Window or UserControl in the **Layout Tree** to choose its root content. Grid, StackPanel and Canvas accept children. Rectangle is a single shape. Root switching is available for empty layouts.
- **Tools → Convert SVG to AXAML…** accepts path data and basic vector shapes, groups, transforms and solid paints. Use **Copy AXAML** to paste the generated Viewbox and paths into a view. SVG features such as gradients, text, filters, external assets and stylesheets require a different SVG workflow.
- **Tools → Agent MCP…** starts a Streamable HTTP endpoint on localhost for the open AXAML tab. Copy the URL and Authorization header into your MCP client, then close the dialog and leave the designer active in Design or Split mode. The client can discover `inspect_design`, `get_preview`, `set_layout_property` and `convert_svg`. After an edit, inspect again to get the latest revision and offsets. Edits participate in Rider Undo. Closing the editor or choosing **Stop Agent** ends the session. Starting it again issues a fresh URL and token.

## Canvas editing, clipboard and recording

- Drag the grips on the root's right edge, bottom edge or bottom-right corner to resize it. Hold Shift to snap to 10. A Window writes `Width`/`Height`; other roots write `d:DesignWidth`/`d:DesignHeight` when the blend namespace is declared, otherwise `Design.Width`/`Design.Height`, so the runtime size stays unchanged.
- Copy, Cut and Paste work in the canvas and the Layout Tree (Ctrl/⌘+C, X, V, the IDE Edit menu, or the right-click menu). The clipboard carries plain AXAML, so you can paste between the designer and any text editor. A paste goes into the selected panel, otherwise after the selected control. Names get a numeric suffix to stay unique. Grid placement moves to a free cell. Canvas copies are offset by 16 when they would overlap. Attached properties for another parent type are dropped.
- Property fields apply live, 250 ms after typing stops, and on Enter or focus loss. A field keeps focus while the preview re-renders.
- **Avalonia Timeline → Record** arms recording for any editable control and stays armed while you select other controls in the file. Edits to animatable properties in **Avalonia Properties**, and canvas moves and resizes, become keyframes at the playhead. A new track gets a base key at 0 ms. Canvas children keep the transform channels; other controls key the edited property itself, for example Width or Margin. Properties that can't be animated are applied as base values, and the canvas says so. While recording, Properties shows the sampled values at the playhead.

## Visual States

Open **Avalonia Timeline → Visual States** in Design or Split mode and select a
control. Add named states and set the property values for each pose. Add a
directed transition with a duration and easing. Set the same animated properties
in both endpoint states. Use **Go to State** to preview a pose or play its defined
transition from the current pose. Use **Play** or the slider to inspect a specific
transition. **Restore Design** clears the canvas override.

The designer saves each control’s state graph in an AXAML comment. Graph edits
use Rider Undo. **Copy AXAML** exports a native Avalonia resource dictionary with
animations for populated states and their transitions. Merge the dictionary into
your app resources and choose when to run each animation from your own input or
view-model logic. For a control named `Card`, for example:

```csharp
if (this.TryFindResource("Card.Transition.Rest.Faded", out var resource) &&
    resource is Avalonia.Animation.Animation transition)
{
    await transition.RunAsync(Card);
}
```

## Goal

A **WYSIWYG Avalonia AXAML designer** as a JetBrains Rider plugin (no standalone
app). Long-term scope: interactive canvas editing (drag/move/resize), property
panels, then animations and state machines — think Qt Design Studio for Avalonia.

## Architecture

Two components in this repo:

| Piece | Path | Role |
|---|---|---|
| Rider plugin (Kotlin, IJGP 2.20.1, Gradle 9.2, targets Rider 2025.3+ / sinceBuild 253) | `src/main/kotlin/com/avaloniastudio/` | Design `FileEditor` tab on `.axaml`/`.paml`, host lifecycle, canvas |
| Previewer host (.NET 8, Avalonia 12.1.6 headless+Skia) | `previewer/` | Parses AXAML via `AvaloniaRuntimeXamlLoader`, renders real Skia frames → PNG over TCP |

Protocol: `previewer/Protocol.cs` ⇄ `preview/PreviewProtocol.kt` — length-prefixed
JSON headers + optional binary payload. Host prints `PORT:<n>` on stdout at launch.

**Read `AGENTS.md` first** — it documents the build commands, the protocol, and
non-obvious gotchas (Microsoft-JDK build bug, RID-specific publish, LightEdit caveat).

## Verified ✅

- `dotnet build previewer` compiles; host renders correct Fluent-styled frames end-to-end.
- `./gradlew buildPlugin` → `build/distributions/AvaloniaStudio-0.0.1.zip` (~34 MB, previewer bundled inside jar).
- Plugin **loads in Rider 2026.3** (installed at `AppData\Roaming\JetBrains\Rider2026.3\plugins\AvaloniaStudio`; seen in `idea.log` "Loaded custom plugins").
- `FileEditor` interface API-compat confirmed against build 263 jars.

## Not yet verified ⚠️ (first task)

The Design tab has never actually been opened in the IDE (couldn't click the UI).
**Step 1: smoke test.** Open `samples/Gallery.axaml` inside a project → **Design** tab.

Expected: status "Starting preview…" → previewer extracts to
`%LOCALAPPDATA%\JetBrains\Rider2026.3\avalonia-studio\previewer\0.0.1\` →
`dotnet AvaloniaStudio.Previewer.dll` spawns → frame paints (~2s).

If it fails, check (in order):
1. Status text shown in the canvas (error surfaces there).
2. `Local\JetBrains\Rider2026.3\log\idea.log` for `com.avaloniastudio` / exceptions.
3. Whether the file was opened inside a real project — **LightEdit mode ignores
   FileEditorProviders entirely**.
4. Whether a stale `dotnet` previewer is wedged (kill and retry).

## Roadmap

1. **Smoke test + fix** (above).
2. **Canvas polish**: zoom controls, request coalescing (drop stale render seqs
   on the host), render on save vs. debounce, HiDPI scale handling edge cases.
3. **Interaction layer** — the protocol already needs extending:
   - Host side: `Avalonia.Headless.HeadlessWindowExtensions` exposes
     `MouseMove/MouseDown/MouseUp/KeyPress/KeyTextInput/SetRenderScaling` —
     forward Swing input events → host → re-render. This also gives *live*
     animation/interaction later for free.
   - Selection: hit-test in host (`topLevel.GetVisualsAt(point)` or renderer
     hit test) → return control bounds → plugin draws selection overlay.
4. **Editing**: property panel (name → AvaloniaProperty via reflection in host,
   or plugin-side XML PSI edits), two-way AXAML sync. Prefer editing through
   IntelliJ PSI/commands so undo works.
5. **Real-project fidelity**: declarative `App.axaml` styles and local AXAML
   includes are supported. For packaged project assets and compiled controls,
   evaluate reusing
   `Avalonia.Remote.Protocol` + `Avalonia.Designer.HostApp` (the official
   previewer protocol, supports compiled bindings + full app styles).
6. Animations / state machines (later, as designed).

## Notes & known limitations

- The host falls back to `FluentTheme` when there is no project `App.axaml`.
  Project application code, packaged project images and fonts, and compiled
  controls still need explicit preview support. The preview strips `x:Class`.
- Non-`Window` roots render in a chromeless `Window` on a white/light surface
  (headless has no transparency). `Window` roots use their own size/chrome.
- RID-specific ZIPs are available for Windows x64, macOS Apple Silicon, and
  Linux x64. macOS and Linux still need live Rider verification.
- Jar contains ~105 MB of Skia PDBs; exclude `*.pdb` in `publishPreviewer` to slim.
- The user also has the official `avalonia-rider` plugin installed — its source
  (`github.com/ForNeVeR/AvaloniaRider`) is a great reference for the remote
  protocol and editor integration; both plugins coexist as editor tabs.
- `org.gradle.java.home` in `gradle.properties` points at a machine-local JDK —
  required on THIS machine (Microsoft JDK breaks `instrumentCode`); keep it
  machine-specific or move to `~/.gradle/gradle.properties` if repo goes shared.
