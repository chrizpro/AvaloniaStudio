# Workspace & Split Editor

When you open an `.axaml` or `.paml` file in a project, AvaloniaStudio replaces the default single text pane with a unified design editor and three docked tool windows.

![AvaloniaStudio Split Workspace with Layout Tree, Live Skia Canvas, AXAML, Properties, and Timeline](/images/hero-split-workspace.png)

## Editor Modes & Split Orientation

Use the toggle buttons in the top-right corner of the editor toolbar to switch layouts:

| Mode | Description |
| --- | --- |
| **Design** | Full-width live WYSIWYG canvas with toolbar and status bar. |
| **Split** | Default mode. Displays the live canvas and AXAML source editor side-by-side. |
| **AXAML** | Source-only code editor (pauses canvas rendering while hidden). |

In **Split** mode, toggle **Stack panes** to switch between a horizontal side-by-side split and a vertical stacked layout (canvas above, AXAML below). Your split orientation and splitter proportion are saved per project.

## Top Editor Toolbar

### Left Side — View, Guides & Tools

- **Zoom (`−`, `% dropdown`, `+`, `Fit`)**: Switch between `Fit` and fixed zoom presets (`25%`, `50%`, `75%`, `100%`, `125%`, `150%`, `200%`). When zoomed to a fixed scale, **middle-drag** on the canvas to pan. Clicking **Fit** resets pan and centers the preview.
- **Guides ▾**: Toggles rulers, Grid layout overlays, dot grid, crosshair, drag measurements, and alignment guides. See [Guides, Rulers & Snapping](/guide/guides-and-snapping).
- **Refresh**: Forces a full re-render and reloads project resources/assemblies.
- **Tools ▾**:
  - **Convert SVG to AXAML…** — convert an `.svg` file into Viewbox/Paths, `StreamGeometry`, `PathIcon`, or `DrawingImage`.
  - **Import Figma Node JSON…** — map a Figma REST API node response into AXAML.
  - **Agent MCP…** — start/stop the local Streamable HTTP MCP endpoint for this editor tab.
  - **Restart Preview** — restart the headless .NET previewer process if it becomes unresponsive.
  - **Align Selected Canvas Controls ▸** — batch align, match size, or distribute selected sibling controls inside a `Canvas`.

### Center — Status Bar

Displays live context-sensitive feedback:

- Preview status (`Starting preview…`, `Restarting preview…`, or AXAML parse/render errors).
- Drop target hints while dragging controls (for example, `Dock Left in DockPanel` or `Grid · Row 1, column 2 · Insert before Button`).
- Active root resize dimensions and Shift-snap hints.
- Action notices when a move, drop, or animation recording is blocked by read-only markup or bindings.

### Right Side — Theme, State & Mode

- **Theme Picker (`Project theme`, `Light`, `Dark`, `HighContrast`)**: Override the active `ThemeVariant` in the preview without editing your XAML.
- **State Preview (`State: Normal`)**: Force a pseudo-class (`:pointerover`, `:pressed`, `:disabled`, `:focus`, `:checked`) or custom `.class` on the selected control. See [Styles, Themes & Design Tokens](/guide/styling-and-themes).
- **Stack panes** and **Design / Split / AXAML** mode toggles.

## Docked Tool Windows

AvaloniaStudio registers three Rider tool windows (accessible via Rider's tool window stripes or **View → Tool Windows**):

1. **Avalonia Controls** (left dock): Vertically split between the **Layout Tree** (top) and the searchable **Controls** palette (bottom).
2. **Avalonia Properties** (right dock): Live property editor, **Tokens** shelf, style source inspector, binding/event/data-context actions, and control-specific dialogs.
3. **Avalonia Timeline** (bottom dock): Two tabs — **Keyframes** for timeline animation and interactive recording, and **Visual States** for state graphs and transition export.

## Source Synchronization

Selection stays synchronized in both directions when working in **Split** mode:

- **Canvas / Tree → AXAML**: Clicking a control on the canvas or in the Layout Tree highlights its start tag in the AXAML editor and scrolls it into view.
- **AXAML → Canvas / Tree**: Moving the text caret inside any element in the AXAML editor automatically selects that control on the canvas, in the Layout Tree, and in Avalonia Properties.
- **Repeated `DataTemplate` items**: Clicking a repeated item rendered by an `ItemsControl` or `ListBox` `DataTemplate` jumps your AXAML caret directly to the `DataTemplate` definition (opening Split mode if you were in Design-only mode).

## Previewing `TabControl` Tabs

When a `TabControl` contains multiple `TabItem`s, only the active tab is rendered by default. To design a non-active tab without changing `SelectedIndex` in your AXAML:

1. Select the desired `TabItem` in the **Layout Tree**.
2. In **Avalonia Properties**, click **Preview This Tab**.

The preview temporarily switches to render that tab's contents while leaving your markup untouched.

## Stale Preview Protection

While you type in the AXAML editor or after a parse error, the preview frame is marked as **stale** until the next valid frame renders. Visual canvas edits are locked while a frame is stale so you can never accidentally apply an edit against outdated element offsets. Once the AXAML is valid again, the preview refreshes automatically (and nearby `.axaml` changes in the same project trigger automatic refreshes too).
