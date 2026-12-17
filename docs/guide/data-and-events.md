# Data Context, Bindings & Events

AvaloniaStudio connects visual layout editing to real .NET ViewModels, design-time data, element bindings, and C# code-behind event handlers.

## Design-Time Data & `DataContext`

When your project is built, the previewer loads compiled assemblies from the owning `.csproj` so views declaring `Design.DataContext` or `x:DataType` render with real sample data — including `{CompiledBinding}` and repeated `ItemsControl` / `ListBox` templates.

### Setting a Data Context Visually

1. Select a control (or the view root) on the canvas or in the Layout Tree.
2. In **Avalonia Properties**, click **Data Context…**.
3. Choose the scope:
   - **Runtime** (`DataContext`) — available on any control that does not already declare a runtime `DataContext`.
   - **Preview** (`Design.DataContext`) — available on the view root when no `Design.DataContext` is declared yet.
4. Enter the ViewModel type (and namespace prefix if needed) and click **OK**.

If a control already defines a data context, clicking **Data Context…** offers to jump straight to its declaration in AXAML.

### `Design.PreviewWith` & `DataTemplate` Navigation

- **Resource / Style / Template previews**: Files declaring `Design.PreviewWith` render inside their declared preview host so styles and templates can be designed in context.
- **Jumping to a `DataTemplate`**: In views with an `ItemsControl` or `ListBox` bound to design-time data, clicking a rendered repeated item on the canvas jumps the AXAML editor straight to the `<DataTemplate>` that produced it (switching from Design to Split mode automatically if needed).

## Visual Data Binding (`Set Binding…`)

1. Select a control and open the **`⋯`** menu next to any bindable property in **Avalonia Properties**.
2. Choose **Set Binding…** (or **Edit Binding…** when **`ƒx`** is shown).
3. In the **Bind `<Property>`** dialog:
   - **View model or named control**: Pick directly from discovered ViewModel properties (based on the active data context) or named controls in the file (e.g., `#NameBox.Text`).
   - **Path or expression**: Type or refine a data-context path (such as `Title`), a named control expression (`#NameInput.Text`), or a full Avalonia `{Binding ...}` expression.
   - **Mode**: Choose the binding mode (`Default`, `OneWay`, `TwoWay`, `OneTime`, `OneWayToSource`); changing Mode rewrites the expression automatically.
   - **Remove a binding**: Leave **Path or expression** blank and click **Apply**.
4. Click **Apply** to write the binding cleanly into AXAML.

## Wiring C# Event Handlers

AvaloniaStudio can bind AXAML control events and automatically generate the matching C# handler method in your code-behind partial class using Roslyn syntax analysis.

1. Select a control that exposes events (e.g., `Button`, `TextBox`, `CheckBox`) and open **Event Handlers…** either:
   - From **Avalonia Properties → Event Handlers…**, or
   - By **right-clicking** the control on the canvas and choosing **Event Handlers…**.
2. Ensure the view root has `x:Class="Your.Namespace.ViewName"` and a matching `.axaml.cs` partial class.
3. In the **Event Handlers** dialog:
   - Pick the event (such as `Click`, `TextChanged`, `IsCheckedChanged`).
   - Enter a handler method name (or clear it to remove the attribute from AXAML).
   - Confirm the target `.axaml.cs` code-behind file.
4. Click **OK**.

AvaloniaStudio updates both the AXAML attribute and inserts the C# method signature into the partial class inside a single Rider Undo action, then navigates your editor caret directly to the generated C# method.
