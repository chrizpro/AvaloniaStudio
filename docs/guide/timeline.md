# Timeline & Keyframe Recording

The **Keyframes** tab of the **Avalonia Timeline** tool window (bottom dock) lets you author, scrub, ease, play back, and interactively record native Avalonia `<Style.Animations>` directly in AXAML.

![Keyframe Timeline Recording, Cubic Bezier Easing Curve, and Visual States](/images/timeline-and-visual-states.png)

## How Timeline Animations Are Stored

Timeline tracks are stored as standard Avalonia `<Style.Animations>` inside your AXAML markup (targeting `ControlType#Name`, marked with an `<!-- AvaloniaStudio timeline -->` comment).

- If the selected control does not have a `Name` / `x:Name`, AvaloniaStudio automatically generates a unique name (such as `AnimationTarget`) when you write the first keyframe.
- Existing `Cue` tracks are read automatically; edits write `KeyTime` with millisecond precision.
- Renaming an animated control in **Avalonia Properties** keeps its animation `Selector` in sync automatically.

## Timeline Interface Overview

### Top Row — Track & Time Controls

- **Target label**: Shows the currently selected control.
- **Property dropdown**: Lists all animation tracks currently on the selected control.
- **Add Track…**: Opens a searchable dialog of animatable properties for the selected control. You can also add a track directly from **Avalonia Properties** via **`⋯` → Add to Timeline**.
- **Duration (ms)**: Total track duration in milliseconds (must reach or exceed the last keyframe).
- **Time (ms)**: Current playhead position in milliseconds.
- **Hold Keyed Values**: Checked by default. While scrubbing, holds each property's last keyed value so you can inspect exact poses; **Play** always interpolates smoothly.

### Center — Interactive Ruler & Curve Preview

- Displays time ticks across the track duration, **blue diamonds** for keyframes, an **orange playhead line**, and a live curve preview between adjacent keyframes.
- **Click near a diamond** to snap the playhead to that keyframe; press **Delete** while the ruler is focused to remove it.
- **Drag anywhere along the ruler** to scrub the canvas live through the animation.

### Bottom Row — Authoring & Playback Controls

- **Value**: Type-aware editor for the active property at the current playhead time (supports numbers, brushes/colors, thicknesses, booleans, etc.). Editing stages a live preview draft on the canvas before committing.
- **Set Keyframe** (or **Set N Keyframes** when multiple properties have staged drafts at the same time): Commits the value(s) at the current playhead into AXAML.
- **Record**: Arms interactive recording (see [Recording Gestures & Property Edits](#recording-gestures-property-edits)).
- **Reset Transform**: Resets animated `TranslateTransform`, `RotateTransform`, and `ScaleTransform` channels to identity (`0` / `1`) at the current playhead, or clears an editable `RenderTransform` rotation on a `Canvas` child.
- **Delete Keyframe**: Removes the keyframe at the current playhead (removing the last keyframe removes the track).
- **Track Easing… / Segment Easing…**: Opens the cubic Bezier easing curve editor.
- **Play / Stop**: Plays all tracks on the selected control from `0 ms` to the longest track duration.
- **Show Base Values / Discard Draft**: Stops playback, discards unsaved drafts at the current time, and restores the control's base design values on the canvas.

## Editing Easing Curves (`KeySpline` & Track Easing)

AvaloniaStudio supports both **whole-track easing** and **per-segment `KeySpline` curves**:

- When the playhead is positioned inside a segment between two keyframes (`left.time < time <= right.time`), the button reads **Segment Easing…** (or **Segment Curve: Custom…**) and edits the `KeySpline` on the ending keyframe.
- Otherwise, the button reads **Track Easing…** and edits the easing across the entire track.

In the **Timeline Easing Curve** dialog:

- Pick a preset: **Linear**, **Ease In**, **Ease Out**, **Ease In-Out**, or **Custom**.
- Drag either cubic Bezier control point directly on the interactive graph, or enter exact `X1`, `Y1`, `X2`, `Y2` coordinates (`0.0` to `1.0`).

## Recording Gestures & Property Edits

**Record** mode turns direct canvas manipulation and Properties edits into keyframes automatically:

1. Select an editable control and click **Record** (the button turns red: **`● Recording`**).
2. Move the playhead (**Time (ms)** or scrub the ruler) to your desired timestamp (e.g., `500 ms`).
3. Make changes in either place:
   - **Edit animatable properties** in **Avalonia Properties** (for example, `Opacity`, `Background`, `Width`, `Margin`, `Canvas.Left`).
   - **Move, resize, or rotate on the canvas**:
     - For **`Canvas` children**, canvas moves, resizes, and rotations automatically record into `TranslateTransform.X`/`Y`, `ScaleTransform.ScaleX`/`ScaleY`, and `RotateTransform.Angle`.
     - For **non-Canvas controls**, drags key the edited layout property itself (or `RotateTransform.Angle` for rotations).
4. **Automatic base key at `0 ms`**: When recording creates a brand-new track at a time greater than `0 ms`, AvaloniaStudio automatically inserts a starting keyframe at `0 ms` using the control's base value.
5. **Multi-control recording**: **Record** stays armed as you select other controls within the same AXAML file, so you can choreograph multiple elements without toggling Record off and on.
6. **Live sampled Properties**: While recording is armed, **Avalonia Properties** displays the sampled values at the playhead so every edit builds on what you currently see on the canvas.
7. **Non-animatable properties**: If you edit a property that cannot be animated while recording is armed, AvaloniaStudio applies it as a base value and notifies you in the status bar.

Click **`● Recording`** again when finished to disarm recording.
