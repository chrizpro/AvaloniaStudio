# Grids, Panels & Alignment

AvaloniaStudio provides visual tools tailored to each Avalonia layout container — `Grid`, `StackPanel`, `WrapPanel`, `DockPanel`, and `Canvas` — without hiding or rewriting the underlying AXAML layout model.

## Working with `Grid`

### Editing Rows & Columns

You have three ways to manage Grid track definitions:

1. **Quick count in Properties**: Select a `Grid` and edit **Rows** or **Columns** in **Avalonia Properties**.
2. **Grid Tracks dialog**: Click **Edit Grid Tracks…** in **Avalonia Properties** to edit exact row and column track sizes (`Auto`, `*`, `2*`, pixel values) in a structured dialog.
3. **Interactive canvas headers (`Grid Tracks` mode)**:
   - Select a `Grid`, open the floating **`Layout ▾`** menu (or press **`L`**), and choose **Grid Tracks**.
   - Track headers (`R0`, `R1`, … on the left; `C0`, `C1`, … along the top) appear directly around the Grid.
   - **Click** any header to open its menu:
     - **Insert row/column before**
     - **Insert row/column after**
     - **Split row/column**
     - **Auto**
     - **Star (`*`)**
     - **Pixels (`<current px>`)**
   - **Drag** a header edge to resize that track to an exact pixel dimension.

### Placing & Spanning Children

- **Move between cells**: Drag any child inside a `Grid` to drop it into another cell; `Grid.Row` and `Grid.Column` update automatically.
- **Adjust RowSpan / ColumnSpan**:
  - Edit **Row span** and **Column span** spinners in **Avalonia Properties**, or
  - Select the child, open **`Layout ▾` → Grid Span…**, and adjust the inline spinners with live canvas preview.
- AvaloniaStudio checks Grid bounds and occupied cells before applying span changes so controls don't silently collide.

### Inspecting All Grids at Once

Enable **Guides → Show all Grid layouts** in the editor toolbar to overlay bounds and measured track divisions for every visible, source-mapped `Grid` (including nested Grids). See [Guides, Rulers & Snapping](/guide/guides-and-snapping).

## Working with `StackPanel` & `WrapPanel`

- In **Avalonia Properties**, the **Layoutable** section exposes **Orientation** and **Spacing** (`StackPanel`) or **ItemSpacing** / **LineSpacing** (`WrapPanel`).
- On the canvas, select a `StackPanel` or `WrapPanel`, open **`Layout ▾` → Panel Gaps**, and drag the `↔` or `↕` handles that appear between adjacent children to adjust spacing visually.

## Working with `DockPanel`

When dragging a control from the **Controls** palette (or dropping an SVG / custom control) over a `DockPanel`, AvaloniaStudio highlights the hovered dock zone (`Left`, `Top`, `Right`, `Bottom`, or `Fill`) in the status bar and automatically writes `DockPanel.Dock="..."` on drop.

## Working with `Canvas`

### Anchored Offsets (`Left`, `Top`, `Right`, `Bottom`)

Controls inside a `Canvas` preserve whichever anchors you already use in AXAML (for example, `Canvas.Right` + `Canvas.Top` instead of forcing `Canvas.Left`).

- Dragging a `Canvas` child updates its active anchor properties.
- In **Avalonia Properties**, edit `Left`, `Top`, `Right`, or `Bottom` directly. Enter **`Auto`** to remove an offset attribute cleanly.

### Batch Aligning Canvas Controls

You can align, match sizes, or evenly distribute multiple sibling controls inside the same `Canvas`:

1. In the **Layout Tree**, multi-select two or more direct children of the same `Canvas` using **Ctrl/⌘+Click** or **Shift+Click**.
   - The **first** control you select is used as the reference anchor for alignment and size matching.
   - Distribution commands require at least **3** selected siblings.
2. Open **Tools → Align Selected Canvas Controls** in the editor toolbar and choose an action:

| Group | Commands |
| --- | --- |
| **Align** | `Align Left`, `Align Horizontal Centers`, `Align Right`, `Align Top`, `Align Vertical Centers`, `Align Bottom` |
| **Size** | `Match Width`, `Match Height` |
| **Distribute** | `Distribute Horizontal Gaps`, `Distribute Vertical Gaps` |

All batch changes apply in a single Rider Undo step.

::: info Requirements for batch Canvas commands
Batch commands are enabled when all selected controls share the same direct `Canvas` parent, are not rotated, and have editable position/size attributes (not bound expressions).
:::
