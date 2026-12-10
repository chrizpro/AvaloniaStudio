# Phase 1 Rider acceptance check

Open the sample project and select Split for `LayoutWorkflow.axaml`. Before starting, note the order of the first two text fields. Use a Button as the temporary control so that it is easy to distinguish from the fields. Undo each exercise before continuing.

| Exercise | Expected result |
|---|---|
| Click two TextBox rows in the Layout Tree, then click the first again. | Each click selects that exact row. The source highlights the corresponding opening tag and the preview outlines the matching field. |
| Drag a Button from Controls to the tree slot between those fields. Release when the insertion line appears. | The Button appears between the same two siblings in the tree, preview, and AXAML. One Undo removes it. |
| In the Layout Tree, drop a Button onto the StackPanel row. Still in the tree, drag its new row before the first field, then onto the Canvas row. | The first drop adds a child. The next two gestures reorder it and change its parent. Undo the three gestures one at a time and verify the intermediate order and parent. |
| Search Controls for StackPanel. Drag the StackPanel item onto the design surface between two text fields and release on the blue insertion line. | A nested StackPanel appears between the fields in AXAML and the tree. The empty panel has no background of its own. Undo should remove it. |
| Drag a Button from Controls straight onto the preview between two fields. Repeat with a different gap. | The blue line follows the pointer. Each drop inserts exactly one Button in the indicated slot. Undo removes only that insertion. |
| After undoing, compare the AXAML with the starting sample. | All original controls, attributes, and ordering are restored. |

For automated checks on Windows, run `./gradlew.bat designerSmoke buildPlugin --offline`, then `python tests/preview_smoke.py build/previewer/win-x64/AvaloniaStudio.Previewer.dll` with Pillow installed.
