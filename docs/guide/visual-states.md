# Visual States & Transitions

The **Visual States** tab of the **Avalonia Timeline** tool window lets you design named UI poses (such as `Rest`, `Focused`, `Expanded`, `Faded`) and animated directed transitions between them, preview them live on the canvas, and export native Avalonia `Animation` resources ready for your C# code.

## Creating States & Poses

![Visual States poses, transition scrubbing, and Keyframes Bezier easing](/images/timeline-and-visual-states.png)

1. Open **Avalonia Timeline → Visual States** in Design or Split mode and select a control.
2. Under **States**, click **Add…** to create a named state (names use letters, digits, and underscores, starting with a letter or underscore).
   - Use **Rename…** to rename a state (linked transitions update automatically).
   - Use **Remove** to delete a state and its linked transitions.
3. With a state selected in the dropdown, click **Set Property…** to add or edit an animatable property value for that pose (for example, `Canvas.Left`, `Background`, `Opacity`, `Width`).
4. Use **Remove Property** to remove the selected property entry from that state.

## Adding Directed Transitions

Once a control has at least two states:

1. Under **Transitions**, click **Add…** (or **Edit…** / **Remove** for an existing transition).
2. Configure:
   - **From** and **To** state names (must be distinct; each directed pair is unique).
   - **Duration (ms)**: Positive transition length in milliseconds (default `300`).
   - **Easing**: `Linear`, `Ease in`, `Ease out`, or `Ease in and out`.
3. Click **OK**.

::: tip Matching endpoint properties
Make sure both the **From** and **To** states define the same set of animated properties. If a property is only present on one endpoint, Visual States alerts you in the status line before previewing or exporting.
:::

## Previewing States & Transitions on the Canvas

- **Go to State**: Applies the selected state's property pose directly to the canvas. If a directed transition exists from the canvas's *current* previewed state to the newly selected state, **Go to State** automatically plays that transition.
- **Play / Stop**: Plays the currently selected transition from `0 ms` to its full duration.
- **Transition slider**: Drag the slider under **Transitions** to scrub to any exact millisecond along the selected transition.
- **Restore Design**: Clears the canvas preview override and returns the control to its base AXAML design values. (Hiding or switching away from the Visual States tab also clears the preview automatically.)

## How State Graphs Are Stored

AvaloniaStudio persists each control's state graph inside an AXAML comment on that element (`<!-- AvaloniaStudio visual-states v1:... -->`). All graph edits participate in Rider's standard Undo/Redo history and have zero runtime overhead.

## Exporting & Running in Your App

Click **Copy AXAML…** to export a native Avalonia `ResourceDictionary` containing `<Animation>` entries for every populated state and transition, prefixed by the control's name (or type).

1. Paste and merge the exported `ResourceDictionary` into your view or application resources.
2. Trigger any exported state or transition animation from your C# event handler or view-model logic using `TryFindResource` and `RunAsync`:

```csharp
if (this.TryFindResource("Card.Transition.Rest.Faded", out var resource) &&
    resource is Avalonia.Animation.Animation transition)
{
    await transition.RunAsync(Card);
}
```

Try an existing state graph right away by opening `samples/TimelineDemo.axaml` and selecting `AnimatedCard`.
