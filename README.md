# AvaloniaStudio

**A WYSIWYG Avalonia AXAML designer plugin for JetBrains Rider.**

Design Avalonia UI views visually inside Rider with a real headless Skia renderer, synchronized Split AXAML editing, direct canvas manipulation, live properties & design tokens, keyframe animation recording, visual states, SVG/Figma import, and a built-in local MCP server for AI agents.

[![User Guide](https://img.shields.io/badge/Docs-WYSIWYG%20User%20Guide-2764D6?style=flat-square)](https://chrizpro.github.io/AvaloniaStudio/)
[![Rider](https://img.shields.io/badge/JetBrains%20Rider-2025.3%2B-000000?style=flat-square&logo=rider)](https://www.jetbrains.com/rider/)
[![.NET 8](https://img.shields.io/badge/.NET-8.0-512BD4?style=flat-square&logo=dotnet)](https://dotnet.microsoft.com/)
[![Avalonia](https://img.shields.io/badge/Avalonia-12-8B44AC?style=flat-square)](https://avaloniaui.net/)
[![Platforms](https://img.shields.io/badge/Platforms-Windows%20%7C%20macOS%20%7C%20Linux-4c1?style=flat-square)](#building-from-source)

> **Full documentation:** Read the [AvaloniaStudio WYSIWYG User Guide](https://chrizpro.github.io/AvaloniaStudio/) for step-by-step workflows, shortcuts, and troubleshooting.

![AvaloniaStudio WYSIWYG Split Editor in JetBrains Rider](docs/public/images/hero-split-workspace.png)

---

## Top Features

### 1. Real Skia Live Preview & Synchronized Split Editor
- **True Avalonia rendering**: A bundled headless .NET 8 Avalonia + Skia previewer streams crisp PNG frames over local TCP with HiDPI scaling, zoom presets (`25%`–`200%`, `Fit`), and middle-drag panning.
- **Design, Split, or AXAML modes**: Switch layouts on the fly and toggle side-by-side or stacked Split panes (`Stack panes`).
- **Two-way selection sync**: Clicking any control on the canvas or Layout Tree highlights and scrolls to its AXAML tag; moving the caret in AXAML selects that control on the canvas.
- **Stale-frame safety & Rider Undo**: Every visual edit writes clean AXAML through Rider's command system so `Ctrl/⌘+Z` undoes everything predictably, while stale frames lock visual edits until syntax errors are fixed.

### 2. Direct Canvas Manipulation & Floating Layout Tools
- **Drag-and-drop Control Palette**: Built-in groups (`Common`, `Input`, `Display`, `Navigation`, `Shapes`, `Layout`), auto-discovered `More Avalonia Controls`, and your own compiled project `Custom` `UserControl`s (auto-declaring `xmlns` prefixes on drop).
- **Move, resize, rotate & root grips**: Drag controls inside `Canvas`, `Grid`, `StackPanel`, `WrapPanel`, and `DockPanel`; drag view root grips (`Shift` snaps to 10) writing `Width`/`Height` for `Window`s and `d:DesignWidth`/`Design.Width` for `UserControl`s.
- **Floating `Layout ▾` tool (`L`)**: Switch directly on the canvas between `Transform`, `Margin` edge handles, `Resize`, `Rotate`, inline `Padding…` / `Grid Span…` spinners, clickable/draggable `Grid Tracks` (`R0`/`C0` insert, split, `Auto`, `*`, pixel drag), `Panel Gaps`, and a 9-point alignment matrix.
- **Smart Guides & Batch Canvas Alignment**: Rulers, dot grid, crosshair, live drag measurements, `Shift`-to-snap alignment guides, **Show all Grid layouts** (including nested Grids), and batch align / match size / distribute commands for `Canvas` siblings.
- **Plain-AXAML Clipboard**: `Copy`, `Cut`, and `Paste` between the canvas, Layout Tree, and any text editor — with automatic unique renaming, free Grid cell placement, overlap offsetting on `Canvas`, and attached-property cleanup.

![Canvas Guides, Measured Grid Overlays, and Floating Layout Tools](docs/public/images/canvas-guides-and-grids.png)

### 3. Live Properties Inspector, Design Tokens & Style Diagnostics
- **Apply as you type**: Edits commit 250 ms after typing pauses (and on `Enter` or blur), keeping field focus while frames re-render and merging consecutive edits into a single Undo step.
- **Full Avalonia coverage**: Searchable sections, `All properties` mode, 4-edge `Margin`/`Padding` editors, `Canvas` offsets (`Auto`), `Edit Grid Tracks…`, literal `ComboBox`/`ListBox` item editors (`Edit Items…`), and non-destructive `TabItem` preview (`Preview This Tab`).
- **Themes & State Preview**: Test `Light`, `Dark`, and `HighContrast` `ThemeDictionaries` or force `:pointerover`, `:pressed`, `:disabled`, `:focus`, `:checked`, or custom `.class` styles on any control — with direct shared-style setter editing.
- **Style Sources & Design Tokens**: Inspect effective vs. overridden setters and jump straight to `<Setter>` locations (`Go to Setter…`), or create and drag-and-drop brush tokens (`{DynamicResource ...}`) from the **Tokens** shelf.

![Live Light and Dark Theme Preview, Design Tokens, and Style Source Inspection](docs/public/images/themes-and-tokens.png)

### 4. Design-Time Data, Visual Bindings & C# Event Wiring
- **Live design-time data**: Loads compiled assemblies from your `.csproj` to render `Design.DataContext`, `Design.PreviewWith`, and `{CompiledBinding}` views — click any repeated `DataTemplate` item on the canvas to jump directly to its `<DataTemplate>` in AXAML.
- **Visual Binding Dialog**: Pick discovered ViewModel properties or `#NamedControl.Property` expressions and switch binding modes without memorizing syntax.
- **Roslyn-backed C# Event Handlers**: Bind events from the Properties panel or canvas context menu to generate and navigate directly to the matching partial-class C# handler method in `.axaml.cs`.

### 5. Keyframe Timeline, Interactive Recording & Visual States
- **Native `<Style.Animations>` Timeline**: Add animatable property tracks, scrub millisecond-precision keyframes on an interactive ruler, and sculpt whole-track or per-segment `KeySpline` cubic Bezier easing curves.
- **Interactive `Record` Mode**: Arm recording across controls in a file, scrub to any timestamp, and drag/resize/rotate on the canvas or edit in Properties — changes automatically become keyframes (with auto `0 ms` base keys and `Translate`/`Scale`/`Rotate` channels on `Canvas` children).
- **Visual States & Resource Export**: Author named UI poses and directed eased transitions, scrub or play them live with `Go to State`, store the graph cleanly in AXAML comments, and export ready-to-run Avalonia `ResourceDictionary` animations (`RunAsync`).

![Keyframe Timeline Recording, Cubic Bezier Easing Curves, and Visual States](docs/public/images/timeline-and-visual-states.png)

### 6. Native SVG & Figma Node Import
- **SVG to AXAML**: Drag `.svg` files straight onto the canvas or Layout Tree, or use **Tools → Convert SVG to AXAML…** to output an `Editable view` (`Viewbox` + `Path`s), `StreamGeometry`, `PathIcon`, or `DrawingImage`.
- **Figma Node JSON Import**: Convert a single Figma REST API frame (`Tools → Import Figma Node JSON…`) into `StackPanel`/`Grid`/`Border`/`TextBlock`/`Path` AXAML with transparent import notes before copying or inserting.

### 7. Built-in Local MCP Server for AI Agents
- **Opt-in Streamable HTTP endpoint**: Open **Tools → Agent MCP…** to expose the active designer tab on `127.0.0.1` with a fresh per-session bearer token and copy-paste client config.
- **Structured visual loop**: Exposes `inspect_design`, `get_preview` (live PNG), `set_layout_property`, `insert_svg`, and `convert_svg` — all revision-checked and backed by Rider's Undo stack.

---

## Quick Start

### Prerequisites
- **JetBrains Rider** `2025.3` or newer
- **.NET 8 Runtime** available on `PATH`

### Install
1. Build the plugin archive (see [Building from Source](#building-from-source)) or download the platform `.zip` (`win-x64`, `osx-arm64`, or `linux-x64`) from Releases.
2. In Rider, open **Settings / Preferences → Plugins → ⚙ → Install Plugin from Disk…** and select the `.zip`.
3. Restart Rider.

### Open a View
1. Open a `.sln` or `.csproj` in Rider (for example, [`samples/AvaloniaStudio.Sample.csproj`](samples/AvaloniaStudio.Sample.csproj)) and build once.
2. Open any `.axaml` or `.paml` file — it opens in **Split** mode alongside **Avalonia Controls**, **Avalonia Properties**, and **Avalonia Timeline**.
3. Create new views with code-behind via **Right-click folder → New → Avalonia View**.

> **Note:** Open `.axaml` files inside a Rider project/solution, not standalone via LightEdit (`rider64.exe file.axaml`), because LightEdit does not load custom design editor tabs.

---

## Documentation

The full WYSIWYG User Guide is hosted on GitHub Pages and lives in [`docs/`](docs/):

- **[User Guide Home](https://chrizpro.github.io/AvaloniaStudio/)** ([`docs/index.md`](docs/index.md))
- **[Installation & Setup](https://chrizpro.github.io/AvaloniaStudio/getting-started/installation)** · **[Workspace & Split Editor](https://chrizpro.github.io/AvaloniaStudio/getting-started/workspace)**
- **[Canvas Editing & Controls](https://chrizpro.github.io/AvaloniaStudio/guide/canvas-and-controls)** · **[Layout Tree & Hierarchy](https://chrizpro.github.io/AvaloniaStudio/guide/layout-tree)**
- **[Grids, Panels & Alignment](https://chrizpro.github.io/AvaloniaStudio/guide/grids-and-alignment)** · **[Guides, Rulers & Snapping](https://chrizpro.github.io/AvaloniaStudio/guide/guides-and-snapping)**
- **[Properties Inspector](https://chrizpro.github.io/AvaloniaStudio/guide/properties)** · **[Styles, Themes & Design Tokens](https://chrizpro.github.io/AvaloniaStudio/guide/styling-and-themes)** · **[Data Context, Bindings & Events](https://chrizpro.github.io/AvaloniaStudio/guide/data-and-events)**
- **[Timeline & Keyframe Recording](https://chrizpro.github.io/AvaloniaStudio/guide/timeline)** · **[Visual States & Transitions](https://chrizpro.github.io/AvaloniaStudio/guide/visual-states)**
- **[SVG & Figma Import](https://chrizpro.github.io/AvaloniaStudio/guide/svg-and-figma)** · **[Agent MCP Integration](https://chrizpro.github.io/AvaloniaStudio/guide/agent-mcp)**
- **[Keyboard Shortcuts](https://chrizpro.github.io/AvaloniaStudio/reference/shortcuts)** · **[Sample Views](https://chrizpro.github.io/AvaloniaStudio/reference/samples)** · **[Troubleshooting](https://chrizpro.github.io/AvaloniaStudio/reference/troubleshooting)**

---

## Try the Included Samples

Open [`samples/AvaloniaStudio.Sample.csproj`](samples/AvaloniaStudio.Sample.csproj) in Rider to try every major workflow out of the box:

| Sample | Demonstrates |
| --- | --- |
| [`StudioDashboard.axaml`](samples/StudioDashboard.axaml) | Multi-panel dashboard with Light/Dark `ThemeDictionaries`, KPI cards, `ProgressBar`, `Slider`, `ToggleSwitch`, and nested `Grid` layouts |
| [`MainWindow.axaml`](samples/MainWindow.axaml) | Starter view for drag-and-drop, live property edits, clipboard, and Undo |
| [`LayoutWorkflow.axaml`](samples/LayoutWorkflow.axaml) | Responsive form, anchored Canvas siblings, Shift snapping, batch alignment, Grid tracks, `Edit Items…`, `Preview This Tab` |
| [`StylingWorkflow.axaml`](samples/StylingWorkflow.axaml) | `Light`/`Dark`/`HighContrast` `ThemeDictionaries`, `:pointerover` & `.primary` state previews, Design Tokens, style origins |
| [`DesignData.axaml`](samples/DesignData.axaml) | `Design.DataContext`, `{CompiledBinding}`, click-to-navigate `<DataTemplate>` |
| [`TimelineDemo.axaml`](samples/TimelineDemo.axaml) | Keyframe timeline with `SplineEasing`, interactive `Record` mode, and Visual States (`Rest` → `Focused`) |
| [`GridOverlayDemo.axaml`](samples/GridOverlayDemo.axaml) / [`NestedGrids.axaml`](samples/NestedGrids.axaml) | Nested Grid layouts for **Guides → Show all Grid layouts** and floating track headers |
| [`OperationsDashboard.svg`](samples/OperationsDashboard.svg) | Drag-and-drop SVG import and **Convert SVG to AXAML…** |

---

## Building from Source

Requires a **non-Microsoft JDK 17+** (IntelliJ Platform Gradle Plugin's `instrumentCode` fails on Microsoft JDK builds) and the **.NET 8 SDK**.

```bash
# Build plugin + bundled previewer for the current platform
./gradlew buildPlugin

# Or package for a specific platform RID
./gradlew buildPlugin -PpreviewerRid=win-x64
./gradlew buildPlugin -PpreviewerRid=osx-arm64
./gradlew buildPlugin -PpreviewerRid=linux-x64

# Launch a sandboxed Rider 2025.3 instance with AvaloniaStudio loaded
./gradlew runIde

# Run in-process editing and layout smoke tests
./gradlew designerSmoke

# Run headless previewer render & recovery checks (requires Pillow)
python tests/preview_smoke.py build/previewer/<rid>/AvaloniaStudio.Previewer.dll
```

### Building the Docs Site Locally

```bash
cd docs
npm install
npm run docs:dev     # Live preview at http://localhost:5173/AvaloniaStudio/
npm run docs:build   # Production static build in docs/.vitepress/dist
```

---

## Architecture

| Component | Path | Responsibility |
| --- | --- | --- |
| **Rider Plugin** (Kotlin, IJGP 2.20, Gradle 9) | [`src/main/kotlin/com/avaloniastudio/`](src/main/kotlin/com/avaloniastudio/) | Split `.axaml`/`.paml` editor, design canvas, docked tool windows, AXAML editing engine, MCP server |
| **Previewer Host** (.NET 8, Avalonia 12 + Skia) | [`previewer/`](previewer/) | Headless Avalonia host rendering Skia PNG frames, hit-test targets, style/timeline diagnostics, and Roslyn handler planning over local TCP |

For internal protocol details, build gotchas, and contributor notes, see [`AGENTS.md`](AGENTS.md) and [`ROADMAP.md`](ROADMAP.md).
