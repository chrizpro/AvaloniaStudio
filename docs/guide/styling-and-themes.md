# Styles, Themes & Design Tokens

AvaloniaStudio renders declarative project resources and local AXAML style includes directly in the live preview, and gives you visual tools to test themes, inspect style origins, edit shared styles, and reuse design tokens.

![Live Light and Dark Theme Preview alongside Design Tokens and Style Source Inspection](/images/themes-and-tokens.png)

## Previewing Theme Variants

Use the **Theme Picker** dropdown in the top-right editor toolbar to test how your view responds to `ThemeDictionaries` and theme resources:

- **Project theme** (default — uses your project's configured theme or `FluentTheme` fallback)
- **Light**
- **Dark**
- **HighContrast**

Switching themes only affects the designer preview and does not modify your AXAML files.

## Previewing Pseudo-Classes & Style Classes (`State`)

Click the **`State: Normal`** button in the top-right toolbar to force a visual state on the currently selected control:

- **Normal** (default local editing)
- **`:pointerover`**
- **`:pressed`**
- **`:disabled`**
- **`:focus`**
- **`:checked`**
- **Custom class…** — enter any style class name (e.g., `primary` → previews `.primary`)

### Editing Shared Styles in State Mode

When a state other than `Normal` is active:

1. The preview applies matching Avalonia `<Style>` selectors (such as `Button:pointerover` or `Button.primary`) to the selected control.
2. Editing a property or applying a design token in **Avalonia Properties** writes to the matching shared style setter (rather than adding a local attribute on the control).
3. Switch back to **State: Normal** to return to normal local attribute editing.

## Inspecting Effective Values & Style Sources

To find out *why* a control has a particular runtime value:

1. Select the control and click **`⋯`** (or **`ƒx`**) next to any property in **Avalonia Properties**.
2. The top menu line summarizes the effective value's origin.
3. Click **Inspect Style Sources…** to open the **Style Sources** dialog:
   - Lists every candidate setter evaluated by Avalonia, labeled **Effective** or **Overridden**, along with its source selector, priority, and value.
   - Click **Go to Setter…** to jump straight to the matching `<Setter>` in your AXAML style file (if multiple files match, pick the one you want).

## Adding Style Files

Click **Add Style File…** near the top of **Avalonia Properties** to create or wire up a shared AXAML style file in your project. Whenever any sibling `.axaml` file inside your project changes on disk, AvaloniaStudio automatically refreshes the preview to pick up updated styles and resources.

## Design Tokens (`Tokens` Shelf)

Toggle the **`Tokens`** button in the top-right corner of **Avalonia Properties** to open the **Design Tokens** shelf:

- Lists brush/resource tokens discovered in your view and project resource dictionaries (for example, `CardBrush` defined in `ResourceDictionary.ThemeDictionaries`).
- **New Brush…**: Create a new reusable brush resource token.
- **Edit…**: Edit the selected token's definition.
- **Apply a token** in either of two ways:
  1. **Drag and drop** a token from the **Tokens** list directly onto any bindable property field in **Avalonia Properties**.
  2. Click **`⋯` → Use Design Token → `<TokenKey>`** on a property row.

Applying a token writes `{DynamicResource <TokenKey>}` to the property (or to the active shared style setter when State Preview is active).
