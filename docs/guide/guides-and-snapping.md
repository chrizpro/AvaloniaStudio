# Guides, Rulers & Snapping

Use the **Guides ▾** menu in the top-left editor toolbar to toggle visual layout aids on the design canvas. Guides operate in logical Avalonia coordinates and scale smoothly as you zoom.

![Guides menu with Rulers, Show all Grid layouts, Dot Grid, Drag Measurements, and Shift-snapped Alignment Guides](/images/canvas-guides-and-grids.png)

## Guides Menu Options

| Option | Default | What it displays |
| --- | --- | --- |
| **Rulers** | On | Top and left logical-pixel rulers along the canvas edge with adaptive major/minor tick intervals. |
| **Show all Grid layouts** | Off | Draws bounds and measured row/column track divisions for all visible, source-mapped `Grid` containers, including nested Grids. Clicks and drags pass straight through. |
| **Dot Grid** | Off | Subtle repeating dot matrix over the preview surface (16 logical px base spacing, automatically doubling when zoomed out). |
| **Crosshair** | Off | Full-canvas horizontal and vertical cursor guide lines tracking the pointer inside the preview frame. |
| **Drag Measurements** | On | Live distance callouts and dimension ticks showing spacing relative to the parent container or neighboring siblings while dragging. |
| **Alignment Guides (Shift to Snap)** | On | Dynamic alignment lines comparing the dragged control's edges and centers against siblings and parent bounds. |

## How Alignment Guides & Shift Snapping Work

1. Make sure **Guides → Alignment Guides (Shift to Snap)** is checked (enabled by default).
2. Drag a control on the canvas:
   - **Purple dashed lines** indicate nearby edge or center alignments as you pass close to siblings or container boundaries.
   - **Hold `Shift`** while dragging to engage magnetic snapping — the alignment line turns **solid teal/green** and the control locks onto the aligned coordinate.
   - You can press or release `Shift` dynamically mid-drag; the preview updates immediately without restarting the gesture.
3. For **root resizing**, holding **`Shift`** while dragging the root's right, bottom, or corner grip snaps the view width/height to multiples of **10** logical pixels.

## Inspecting Nested Grids

When working on complex multi-panel forms, turn on **Guides → Show all Grid layouts**:

- Uses Avalonia's actual measured track sizes (including `Auto` and `*` rows/columns), not estimates.
- Renders every visible source-mapped `Grid`, including nested Grids inside `Border`s, `TabItem`s, or outer Grids.
- Non-interactive overlay: selection clicks, drag handles, and palette drops pass straight through to the controls underneath.

You can test nested Grid overlays immediately with `samples/GridOverlayDemo.axaml` or `samples/NestedGrids.axaml`.
