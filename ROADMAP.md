# AvaloniaStudio designer roadmap

## Phase 3: source synchronization and design-time data

- Choose side-by-side or stacked panes in Split view.
- Follow a selected control between the AXAML editor and designer.
- Render project design data from a built project and use a declared Design.PreviewWith host for resources, styles, and templates.
- Navigate from a repeated data item to the DataTemplate that defines its appearance.

## Phase 4: styling and bindings

- Inspect effective Avalonia property values and their origins.
- Preview Light, Dark, and HighContrast theme resources and force a state on the selected control.
- Create brush resources and apply tokens from the Properties panel.
- Pick ViewModel properties and named-control bindings.

## Phase 5: timeline animation

- Read existing Cue tracks and write KeyTime with millisecond precision.
- Edit a segment's KeySpline from its ending keyframe.
- Record Canvas move, resize, and rotate gestures as render-transform keyframes.

## Phase 6: assets and agent workflows

- Drop SVG files into the designer or Layout Tree.
- Convert a simple SVG path into StreamGeometry, PathIcon, or DrawingImage.
- Preview a single Figma REST API node as AXAML and review unsupported layers and effects before inserting.
- Insert SVG through MCP using the live document revision and Rider's undo history.

## Preview all Grid layouts

Use **Guides → Show all Grid layouts** to draw bounds and track divisions for visible, source-mapped Grids, including nested Grids. The guides use Avalonia's measured track sizes and scale with zoom. Clicks and drops pass through.
