# SVG & Figma Import

AvaloniaStudio can convert standalone SVG artwork and Figma REST API node exports directly into native, editable Avalonia AXAML.

## Converting & Dropping SVG Files

### Drag-and-Drop SVG Import

Drag any `.svg` file (up to **512 KB**) from your OS file manager or Rider's Explorer directly onto a container on the **design canvas** or in the **Layout Tree**. AvaloniaStudio converts the vector artwork into an editable `<Viewbox><Canvas>…</Canvas></Viewbox>` and inserts it into the target container in a single undoable edit.

### Convert SVG to AXAML Dialog (`Tools → Convert SVG to AXAML…`)

To choose a specific Avalonia output format or copy the generated markup:

1. Open **Tools → Convert SVG to AXAML…** in the editor toolbar and select an `.svg` file.
2. Choose one of four AXAML output formats:

| Output Format | Generated AXAML | Best For |
| --- | --- | --- |
| **Editable view** | `<Viewbox><Canvas><Path … /></Canvas></Viewbox>` | Multi-path illustrations, grouped vectors, transforms, opacity. |
| **StreamGeometry** | `<StreamGeometry>…</StreamGeometry>` | Single-path icon resources stored in a `ResourceDictionary`. |
| **PathIcon** | `<PathIcon Data="…" Foreground="…" Width="…" Height="…" />` | Single filled vector icons (must have a fill and no stroke). |
| **DrawingImage** | `<DrawingImage><GeometryDrawing … /></DrawingImage>` | Single-path vector images used as an `Image.Source` (supports fill and stroke pen). |

3. Review the output and click **Copy AXAML** to paste it into your view or resource dictionary.

::: info Single-path formats
`StreamGeometry`, `PathIcon`, and `DrawingImage` require an SVG that resolves to a single `<Path>` with no transforms or opacity. For multi-path artwork or artwork with transforms/opacity, choose **Editable view**.
:::

### Supported vs. Unsupported SVG Features

- **Supported**:
  - Elements: `<svg>`, `<g>`, `<path>`, `<rect>` (including `rx`/`ry`), `<circle>`, `<ellipse>`, `<line>`, `<polyline>`, `<polygon>` (up to 2,500 elements, max nesting depth 64, max file size 512 KB).
  - Attributes: `viewBox`, `width`/`height`, `preserveAspectRatio` (`xMidYMid`, `meet`, `slice`, `none`), `transform`, `opacity`, solid `fill`/`stroke` paints, `fill-rule` (`nonzero`, `evenodd`), `fill-opacity`, `stroke-width`, `stroke-opacity`, `stroke-linecap`, `stroke-linejoin`, `stroke-miterlimit`, `color`.
- **Not supported** (use an external SVG renderer or simplify first):
  - Gradients, `<text>`, filters, masks/clipPaths, external assets, `<style>` stylesheets, and `DOCTYPE`/external entity declarations.

## Importing a Figma Node (`Tools → Import Figma Node JSON…`)

You can import a single frame exported from the Figma REST API (`GET /v1/files/:key/nodes?ids=:id`) and review any mapping notes before inserting it.

1. Save a Figma file-nodes JSON response (under **1 MB**, up to **500 layers** and **32 nesting levels**).
   - For vector shapes (`VECTOR`, `LINE`, `ELLIPSE`, `POLYGON`, `STAR`, `BOOLEAN_OPERATION`), export from Figma with `geometry=paths` so path geometry is included.
2. In AvaloniaStudio, open **Tools → Import Figma Node JSON…** and pick the `.json` file.
3. Review the **Import Figma** dialog:
   - Any **import notes** (for example, skipped extra effects, multiple fills simplified to the first solid fill, or non-auto-layout frames mapped to a `Grid`) appear clearly above the generated AXAML.
   - Click **Copy AXAML** to copy just the clean AXAML markup (without the notes).
   - If a valid container is currently selected on the canvas, click **Insert Into Selected Container** to insert the converted AXAML immediately with full Undo support.

### How Figma Layers Map to Avalonia

| Figma Node / Feature | Avalonia AXAML Output |
| --- | --- |
| Auto-layout frame (`HORIZONTAL` / `VERTICAL`) | `<Border Padding="…"><StackPanel Orientation="…" Spacing="…">…</StackPanel></Border>` |
| Non-auto-layout frame / group with children | `<Border Padding="…"><Grid RowDefinitions="…" ColumnDefinitions="…">…</Grid></Border>` |
| Leaf `RECTANGLE` / `FRAME` / `COMPONENT` / `INSTANCE` | `<Border Width="…" Height="…" Background="…" BorderBrush="…" CornerRadius="…" />` |
| `TEXT` | `<TextBlock Text="…" FontSize="…" Foreground="…" />` |
| Vector / shape with `fillGeometry` | `<Grid><Path Data="…" Stretch="None" Fill="…" Stroke="…" /></Grid>` |
| First visible `DROP_SHADOW` effect | `BoxShadow="…"` |
| First visible `SOLID` fill / stroke | `#AARRGGBB` `Background` / `Foreground` / `BorderBrush` |
