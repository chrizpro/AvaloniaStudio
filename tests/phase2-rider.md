# Phase 2 Rider acceptance check

Open `LayoutWorkflow.axaml` in Split view. Undo each exercise when finished.

1. Select the outer two-column Grid from the Layout Tree. On the preview, click **C2 → Insert column before**. The right-hand Border should move into the third column. Drop **Controls → Layout → StackPanel** in the new middle cell. Confirm its opening tag has `Grid.Column="1"`. Drop a Button inside that panel. Undo these three changes individually.
2. Drag a Button vertically past another control in the left StackPanel. Inspect the AXAML for a change in sibling order. Hold Alt **before pressing** to test a deliberate margin edit where the layout has room. Drag the Button from the left panel to the right Canvas and check its new parent and Canvas offsets.
3. Select the StackPanel and drag the handle in a gap. Confirm the panel's `Spacing` changes. Select a child, use **Align** or **Spacing → Margin**, and check the affected AXAML attributes. For a Border, also try **Spacing → Padding**.
4. Select a Grid and click a row or column bar to switch between Auto, star, and pixel sizing. Drag the bar to set a pixel size. Select a Grid child and drag a span handle into an empty adjacent cell. Attempting the same drag into an occupied cell should show feedback.
5. For WrapPanel and DockPanel checks, add those layouts in empty cells. Drop several controls into the WrapPanel and test insertion on a second line. In the DockPanel, inspect edge-zone drops and center fill. Avalonia gives the last child the remaining space when `LastChildFill` is enabled.
