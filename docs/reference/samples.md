# Sample Views Walkthrough

The repository includes a ready-to-open Avalonia sample project at `samples/AvaloniaStudio.Sample.csproj` designed to exercise every WYSIWYG workflow. Open `samples/AvaloniaStudio.Sample.csproj` in Rider, build it once, and explore the views below in **Split** mode.

## Included Sample Views

| File | What to Try |
| --- | --- |
| `samples/StudioDashboard.axaml` | Full desktop dashboard with `Light`/`Dark` `ThemeDictionaries`, KPI metric cards, `ProgressBar`, `Slider`, `ToggleSwitch`, and nested `Grid` layouts — ideal for testing theme switching, Grid overlays, and floating Layout tools. |
| `samples/MainWindow.axaml` | Starter window for dragging controls from **Avalonia Controls**, editing properties live, and testing Copy/Cut/Paste and Undo. |
| `samples/LayoutWorkflow.axaml` | Responsive form + a `Canvas` containing `BlueCard`, `GreenCard`, and `AmberCard` with mixed `Canvas.Left` and `Canvas.Right` anchors. Exercises drag measurements, `Shift` snapping, **Tools → Align Selected Canvas Controls**, Grid tracks, **Edit Items…** on `ComboBox`, and **Preview This Tab** on `TabControl`. |
| `samples/StylingWorkflow.axaml` | Demonstrates `ThemeDictionaries` (`CardBrush` for Light, Dark, and HighContrast), `Button:pointerover` and `Button.primary` styles, `Design.DataContext`, and `{Binding Text, ElementName=NameBox}`. Test the **Theme Picker**, **State Preview** (`:pointerover` / `.primary`), **Tokens** shelf, and **Inspect Style Sources…**. |
| `samples/DesignData.axaml` | Uses `Design.DataContext` with `sample:DesignCatalog`, `{CompiledBinding Products}`, and an `ItemsControl` `<DataTemplate>`. Click any rendered product item on the canvas to jump directly to the `<DataTemplate>` in AXAML. |
| `samples/TimelineDemo.axaml` | Contains `AnimatedCard` with both a `<Style.Animations>` timeline track (`SplineEasing`) and an embedded **Visual States** graph (`Rest` → `Focused`). Select `AnimatedCard` and test both **Avalonia Timeline → Keyframes** and **Visual States** (including **Record**, **Go to State**, and **Copy AXAML…**). |
| `samples/GridOverlayDemo.axaml` & `samples/NestedGrids.axaml` | Multi-level Grid layouts ideal for testing **Guides → Show all Grid layouts**, floating **Grid Tracks** headers, and **Grid Span…**. |
| `samples/Gallery.axaml` | General control gallery for quick smoke-testing rendering and zoom/pan. |
| `samples/OperationsDashboard.svg` | Vector SVG sample you can drag onto the canvas/Layout Tree or convert via **Tools → Convert SVG to AXAML…**. |
