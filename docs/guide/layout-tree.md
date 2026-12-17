# Layout Tree & Hierarchy

The **Layout Tree** sits in the upper half of the **Avalonia Controls** tool window and displays the live visual hierarchy of every source-mapped control in your AXAML file.

## Reading Tree Nodes

Each entry displays:

- The control type and instance name (e.g., `Button "SaveButton"` or `Border`).
- **Grid dimensions** for `Grid` containers, e.g., `Grid (3 × 2)` (rows × columns).
- **Grid placement badges** for children inside a `Grid`, e.g., `TextBlock · R1 C0`.

Clicking any node selects it on the canvas, scrolls its start tag into view in Split mode, and loads its properties into **Avalonia Properties**. Clicking a container in the Layout Tree also marks it as the preferred drop target.

## Speed Search

Click inside the Layout Tree and start typing to jump directly to any control by type or name (`TreeSpeedSearch`).

## Drag-and-Drop Reordering & Reparenting

You can restructure your AXAML hierarchy directly inside the Layout Tree:

- **Reorder siblings**: Drag a control above or below a sibling. A blue insertion line with a dot marks the exact slot before release.
- **Reparent into a container**: Drag a control onto a container node (such as a `Border`, `StackPanel`, `Grid`, or `Canvas`) to move it inside.
- **Insert from Controls palette**: Drag built-in controls, `More Avalonia Controls`, or `Custom` project controls directly from the palette below into a specific container or between siblings in the tree.
- **Drop SVG files**: Drag an `.svg` file from your OS file manager or Rider's Explorer directly onto a container in the Layout Tree to convert and insert it.

::: info Grid fullness & bound placement protection
- If you drag onto a `Grid` whose cells are all occupied, the tree rejects the drop and shows a notice in the status bar.
- If a control has bound layout attributes (for example, `Grid.Row="{Binding ...}"` or `Canvas.Left="{Binding ...}"`), reparenting to a different parent is blocked so bindings are not lost; reparent those controls in AXAML.
:::

## Switching the Root Layout

When a `Window` or `UserControl` has an empty layout, you can switch its root container directly from the Layout Tree:

1. Right-click the root `Window` or `UserControl` node in the **Layout Tree**.
2. Choose one of:
   - **Use Grid**
   - **Use StackPanel**
   - **Use Canvas**
   - **Use Rectangle**

`Grid`, `StackPanel`, and `Canvas` accept child controls; `Rectangle` is a single shape root. Once a root layout already contains children or custom markup, root switching is disabled and the menu notes **Change this layout in AXAML**.

## Multi-Selection & Batch Actions

The Layout Tree supports discontiguous multi-selection (**Ctrl/⌘+Click** or **Shift+Click**):

- **Batch Delete**: Select multiple controls and press **Delete** to remove them in one undoable step.
- **Batch Copy / Cut**: Use **Ctrl/⌘+C** or **Ctrl/⌘+X** (or the right-click menu) to copy or cut the selected controls.
- **Batch Canvas Alignment**: Select two or more direct children of the same `Canvas` in the Layout Tree, then open **Tools → Align Selected Canvas Controls** on the editor toolbar. The **first** control you selected acts as the alignment/size reference. See [Grids, Panels & Alignment](/guide/grids-and-alignment#batch-aligning-canvas-controls).
