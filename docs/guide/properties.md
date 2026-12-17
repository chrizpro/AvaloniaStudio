# Properties Inspector

The **Avalonia Properties** tool window (docked on the right by default) provides live, type-aware editing for the currently selected control.

## Live Editing & Undo Merging

- **Apply as you type**: Text and numeric fields automatically commit **250 ms** after you pause typing, as well as immediately on **Enter** or when the field loses focus.
- **Focus preservation**: Editing a property updates the preview in place without rebuilding the inspector form, so your cursor and text selection stay intact while frames re-render.
- **Single-step Undo**: Consecutive live edits to the same property field merge into a **single** Rider Undo step (`Ctrl/⌘+Z`).

::: tip Clearing `Name` / `x:Name`
To prevent accidentally dropping a control's name while editing it, clearing a `Name` field only commits when you press **Enter** (not during live typing). If an animation track targets `#ControlName`, renaming the control automatically updates the matching animation `Selector` in the same Undo step.
:::

## Searching & Viewing All Properties

At the top of **Avalonia Properties**:

- **Search properties**: Filters properties by AXAML attribute name, friendly label (e.g., `Enabled`, `Row span`), or declaring class name (e.g., `Layoutable`, `Border`, `TextBlock`). Searching automatically expands matching sections and reveals extended properties.
- **All properties**: By default, the inspector shows a curated set of common layout, identity, and component properties. Check **All properties** to view the complete property list reported by Avalonia, including inherited and read-only values.

## Sections & Specialized Editors

Properties are grouped into collapsible sections by declaring type (with your expand/collapse state remembered per control type):

- **Layoutable**:
  - `HorizontalAlignment` / `VerticalAlignment` dropdowns.
  - **Margin** (`L`, `T`, `R`, `B` 4-edge editor).
  - **Padding** (`L`, `T`, `R`, `B` numeric spinners on controls that support padding).
  - `Width`, `Height`, and container-specific properties (`Orientation`, `Spacing` on `StackPanel`; `ItemSpacing`, `LineSpacing` on `WrapPanel`; `Left`, `Top`, `Right`, `Bottom` on `Canvas` children — enter `Auto` to clear an offset).
- **Grid & Grid Children**:
  - `Rows` and `Columns` counts on a `Grid`, plus the **Edit Grid Tracks…** button.
  - Zero-based `Grid.Row` / `Grid.Column` inputs and validated `Row span` / `Column span` spinners on Grid children.
- **Control-Specific Buttons**:
  - **Add Style File…** — create/link a style file in your project.
  - **Data Context…** — declare a runtime `DataContext` or preview `Design.DataContext`.
  - **Edit Grid Tracks…** — shown when a `Grid` is selected.
  - **Event Handlers…** — shown when the selected control exposes bindable events.
  - **Edit Items…** — shown on `ComboBox` and `ListBox` to visually add, remove, or reorder literal items.
  - **Preview This Tab** — shown on a `TabItem` inside a `TabControl` to preview that tab without modifying AXAML.

## Property Action Menu (`⋯` / `ƒx`)

Every property row ends with an action button — **`⋯`** for standard values, or **`ƒx`** when the property currently holds a `{Binding}` expression. Click it to access:

| Action | Description |
| --- | --- |
| *(Origin summary)* | Disabled header line showing where the effective runtime value comes from (e.g., local attribute, style, or default). |
| **Inspect Style Sources…** | Opens a detailed breakdown of every effective and overridden setter/origin for this property, with **Go to Setter…** navigation. |
| **Use Design Token ▸** | Applies any discovered brush/resource token as `{DynamicResource <Key>}`. |
| **Set Binding… / Edit Binding…** | Opens the visual data-binding dialog for ViewModel properties or `#NamedControl.Property` expressions. |
| **Reset Local Value** | Removes the local AXAML attribute so the property falls back to styles/defaults (shown when locally set). |
| **Add to Timeline** | Opens **Avalonia Timeline → Keyframes** and adds/selects an animation track for this property (shown for animatable properties). |
| **Choose Color…** | Opens Rider's color picker and writes `#RRGGBB` or `#AARRGGBB` (shown on Brush properties). |

You can also **drag a token** from the **Tokens** shelf at the top of the Properties panel and drop it directly onto any bindable property editor.
