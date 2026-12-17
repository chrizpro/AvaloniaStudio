# Canvas Editing & Controls

AvaloniaStudio lets you build and refine layouts directly on the rendered Skia canvas while writing clean, minimal AXAML edits.

## Adding Controls from the Palette

The **Controls** section at the bottom of the **Avalonia Controls** tool window contains built-in Avalonia controls organized into collapsible groups:

- **Common**: `Button`, `TextBox`, `CheckBox`, `Slider`, `TextBlock`
- **Input**: `AutoCompleteBox`, `CalendarDatePicker`, `DatePicker`, `TimePicker`, `NumericUpDown`, `MaskedTextBox`, `ComboBox`, `RadioButton`, `ToggleButton`, `ToggleSwitch`, `RepeatButton`, `SplitButton`, `DropDownButton`
- **Display**: `Label`, `SelectableTextBlock`, `ProgressBar`, `Image`, `Separator`, `Calendar`
- **Navigation**: `ListBox`, `TreeView`, `TreeViewItem`, `Expander`, `TabControl`, `TabItem`, `Carousel`, `Menu`, `MenuItem`
- **Shapes**: `Rectangle`, `Ellipse`, `Line`, `Path`
- **Layout**: `Grid`, `StackPanel`, `Canvas`, `Border`, `DockPanel`, `WrapPanel`, `UniformGrid`, `RelativePanel`, `ScrollViewer`, `GridSplitter`
- **More Avalonia Controls**: Additional Avalonia controls discovered automatically from the previewer catalog.
- **Custom**: `UserControl` views discovered in your own C# project.

Use the **Search controls** box at the top of the palette to filter across every group (including `More Avalonia Controls` and `Custom`).

### Dropping onto the Canvas

Drag any control from the palette onto a container on the canvas:

- Valid containers highlight as you hover, and the status bar describes the exact insertion point (Grid row/column, DockPanel edge, or sibling insertion slot).
- Dropping onto a `Canvas` sets `Canvas.Left` and `Canvas.Top` at the drop coordinates.
- Dropping onto a `Grid` places the control into the hovered cell (`Grid.Row`, `Grid.Column`).
- Dropping onto a `DockPanel` previews and writes `DockPanel.Dock` (`Left`, `Top`, `Right`, `Bottom`, or `Fill`).
- Dropping onto a `StackPanel` or `WrapPanel` inserts before the nearest sibling or at the end.

### Using Custom Project `UserControl`s

1. Create a `UserControl` (for example with **New → Avalonia View**) and build your project.
2. Expand **Custom** in the **Controls** palette (or search by name).
3. Drag your custom control onto the canvas or Layout Tree.

AvaloniaStudio automatically adds the required `xmlns:custom="using:Your.Namespace"` declaration to the view's root tag if it is not already declared.

## Selecting, Moving, Resizing & Rotating

Click any control on the canvas to select it. Selection outlines and handles appear according to the control's parent layout and editable properties:

- **Move**: Drag the control body (or its move handle) to reposition it.
  - Inside a **`Canvas`**: updates `Canvas.Left`/`Canvas.Right` and `Canvas.Top`/`Canvas.Bottom` according to the control's existing anchors.
  - Inside a **`Grid`**: drags between cells to update `Grid.Row` and `Grid.Column`.
  - Inside a **`StackPanel` / `WrapPanel` / `DockPanel`**: drags to reorder siblings or reparent into another container.
  - Hold **Shift** while dragging to snap to alignment guides (when enabled).
  - Press **Escape** mid-drag to cancel without modifying AXAML.
- **Resize**: Drag the right-edge (`Width`), bottom-edge (`Height`), or bottom-right corner handle on a selected control.
- **Rotate**: When a control supports editable canvas rotation, drag its rotation handle to update `RenderTransform="rotate(...deg)"` (or record `RotateTransform.Angle` when Timeline recording is armed).
- **Delete**: Press **Delete** while the canvas has focus to remove the selected control.

::: tip Read-only or bound properties
If a drag gesture would overwrite a `{Binding}` or markup-controlled property, the canvas blocks the move and explains why in the status bar instead of clobbering your binding.
:::

## Resizing the View Root

Every view root (`Window`, `UserControl`, etc.) exposes three resize grips along its **right edge**, **bottom edge**, and **bottom-right corner**:

1. Drag any grip to resize the design surface (minimum size `40 × 40`).
2. Hold **Shift** while dragging to snap dimensions to multiples of **10**.
3. Release to commit:
   - On a **`Window`** root, AvaloniaStudio updates `Width` and `Height`.
   - On a **`UserControl`** or other non-Window root, AvaloniaStudio writes `d:DesignWidth` / `d:DesignHeight` (when the `xmlns:d` blend namespace is declared) or `Design.Width` / `Design.Height`, keeping your runtime layout untouched.

## Floating Layout Tools (`Layout ▾`)

![Floating Layout menu, measured Grid overlays, and Shift-snapped alignment guides on the design canvas](/images/canvas-guides-and-grids.png)

When you select a control, a compact **`Layout ▾`** pill appears just below (or above) the selection outline. Click it — or press **`L`** while the canvas is focused — to switch canvas interaction modes or quickly set alignment:

| Mode | What it lets you do directly on the canvas |
| --- | --- |
| **Transform** | Default move, resize, and rotate handles. |
| **Margin** | Shows draggable `L`, `T`, `R`, `B` handles around the control to adjust `Margin` edges (and lets you drag the body to shift margin). |
| **Resize** | Lets you drag the control body directly to resize it. |
| **Rotate** | Focuses canvas interaction on rotation. |
| **Padding…** | Opens an inline floating number editor for `Left`, `Top`, `Right`, and `Bottom` padding with live preview before commit. |
| **Grid Span…** | Opens an inline floating number editor for `Grid.RowSpan` and `Grid.ColumnSpan` with live preview and occupancy validation. |
| **Grid Tracks** | Displays clickable and draggable `R0`, `R1`, `C0`, `C1` track headers around the selected `Grid`. |
| **Panel Gaps** | Shows draggable `↔` / `↕` handles between children of a `StackPanel` (`Spacing`) or `WrapPanel` (`ItemSpacing`, `LineSpacing`). |
| **Align (3×3 grid)** | One-click 9-point alignment matrix setting `HorizontalAlignment` and `VerticalAlignment` (`Left`/`Center`/`Right` × `Top`/`Center`/`Bottom`). |

Press **Escape** at any time to return to **Transform** mode.

### Quick Margin Nudging

With the canvas focused and a control selected, press **`Alt + Arrow Keys`** (`←`, `→`, `↑`, `↓`) to nudge the control's `Margin` left or top edge by `1` logical pixel per press.

## Copy, Cut & Paste

Copy, Cut, and Paste work identically on the canvas and in the Layout Tree via **Ctrl/⌘+C**, **Ctrl/⌘+X**, **Ctrl/⌘+V**, Rider's **Edit** menu, or the right-click context menu:

- **Plain AXAML clipboard**: Copies standard AXAML text, so you can copy controls from the canvas and paste into any text editor (or paste valid AXAML from outside directly onto the canvas).
- **Smart destination**: Pastes *inside* the selected container if it accepts drops, otherwise *after* the selected control in its parent.
- **Automatic cleanup**:
  - `Name` / `x:Name` values automatically receive a numeric suffix so names stay unique.
  - Controls pasted into a `Grid` are automatically placed into the next open cell.
  - Controls pasted into a `Canvas` are offset by `16` logical pixels when they would otherwise overlap an existing sibling.
  - Attached properties belonging to a different parent type (such as `Canvas.Left` when pasting into a `StackPanel`) are automatically stripped.

## Context Menu

Right-clicking a control on the canvas opens a context menu with:

- **Copy**, **Cut**, **Paste**
- **Event Handlers…** (when the control exposes bindable events; opens the C# event handler dialog)
