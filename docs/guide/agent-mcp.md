# Agent MCP Integration

AvaloniaStudio includes a built-in, opt-in **Streamable HTTP MCP server** scoped to the currently open AXAML designer tab. It allows AI coding agents and MCP clients to inspect the live rendered control tree, view the rendered PNG preview, apply undoable layout edits, and convert or insert SVG artwork.

## Starting the MCP Server

1. Open your `.axaml` file in **Design** or **Split** mode.
2. Open **Tools → Agent MCP…** in the editor toolbar.
3. AvaloniaStudio starts a local HTTP server bound strictly to `127.0.0.1` on an ephemeral port with a fresh per-session bearer token, and displays a ready-to-paste client configuration:

```json
{
  "mcpServers": {
    "avalonia-studio": {
      "type": "http",
      "url": "http://127.0.0.1:<port>/mcp",
      "headers": {
        "Authorization": "Bearer <session-token>"
      }
    }
  }
}
```

4. Click **Copy Configuration** and paste it into your MCP client.
5. Close the dialog and keep the designer tab open in **Design** or **Split** mode while the agent works.

## Stopping & Session Security

- **Stop Agent**: Reopen **Tools → Agent MCP…** and click **Stop Agent**, or simply close the AXAML editor tab.
- **Fresh credentials**: Restarting the MCP server always binds a new port and generates a brand-new random `Authorization: Bearer` token.
- **Localhost hardening**: Requests are validated for exact `Host`, `Origin`, `Authorization` (constant-time token check), `Content-Type: application/json`, supported `MCP-Protocol-Version` (`2025-11-25`, `2025-06-18`, `2025-03-26`), and a 2 MB request size limit.

## Available MCP Tools

| Tool | Required Arguments | Description |
| --- | --- | --- |
| `inspect_design` | *(none)* | Returns JSON describing the current document `revision`, rendered control tree, selection, logical bounds, UTF-16 control offsets, and editable layout properties. |
| `get_preview` | *(none)* | Returns the latest rendered PNG image for the current AXAML revision. |
| `set_layout_property` | `revision` (string), `offset` (integer), `property` (string), `value` (string) | Updates one editable layout property on the control at `offset` through Rider's standard undoable edit pipeline. |
| `insert_svg` | `revision` (string), `offset` (integer), `svg` (string) | Converts SVG text to editable AXAML and inserts it into the container at `offset` through Rider's undoable edit pipeline. |
| `convert_svg` | `svg` (string) | Converts supported SVG text into standalone editable AXAML without modifying the open file. |

## Recommended Agent Loop

Every mutating tool (`set_layout_property`, `insert_svg`) requires the exact `revision` string and UTF-16 `offset` returned by `inspect_design`:

1. Call `inspect_design` to obtain the current `revision`, control offsets, and editable properties.
2. Optionally call `get_preview` to visually inspect the rendered UI.
3. Call `set_layout_property` or `insert_svg` using the current `revision` and target `offset`.
4. Call `inspect_design` again after the re-render to get the updated `revision` and shifted offsets before making the next edit.

Because every edit runs through Rider's write command system, you can press **Ctrl/⌘+Z** in Rider to undo any change made by an agent.
