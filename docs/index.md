---
title: AvaloniaStudio User Guide
description: Complete user guide for designing Avalonia AXAML views visually inside JetBrains Rider.
---

# AvaloniaStudio User Guide

AvaloniaStudio is a WYSIWYG AXAML designer plugin for **JetBrains Rider**. It pairs a live Skia-rendered Avalonia preview with synchronized AXAML source editing, direct canvas manipulation, a live properties inspector, keyframe timelines, visual states, SVG/Figma import, and an optional local MCP server for AI agents.

Every edit made on the canvas, in the Layout Tree, or in the docked tool windows writes clean AXAML directly to your open file and integrates with Rider's standard Undo/Redo history.

![AvaloniaStudio WYSIWYG Split Editor in JetBrains Rider](/images/hero-split-workspace.png)

## Where to Start

| If you want to… | Read this guide |
| --- | --- |
| Install the plugin and open your first view | [Installation & Setup](/getting-started/installation) |
| Learn the editor modes, toolbar, and tool windows | [Workspace & Split Editor](/getting-started/workspace) |
| Drag controls, move, resize, rotate, and use clipboard actions | [Canvas Editing & Controls](/guide/canvas-and-controls) |
| Reorder elements, switch root containers, or multi-select | [Layout Tree & Hierarchy](/guide/layout-tree) |
| Work with Grids, StackPanel/WrapPanel gaps, and Canvas alignment | [Grids, Panels & Alignment](/guide/grids-and-alignment) |
| Use rulers, dot grids, crosshairs, and Shift snapping | [Guides, Rulers & Snapping](/guide/guides-and-snapping) |
| Edit properties live, manage Grid tracks, or edit literal list items | [Properties Inspector](/guide/properties) |
| Preview themes, inspect style origins, and use design tokens | [Styles, Themes & Design Tokens](/guide/styling-and-themes) |
| Set design-time data, bind properties, and wire C# event handlers | [Data Context, Bindings & Events](/guide/data-and-events) |
| Build and record keyframe animations with cubic Bezier easing | [Timeline & Keyframe Recording](/guide/timeline) |
| Author named visual states, transitions, and export AXAML resources | [Visual States & Transitions](/guide/visual-states) |
| Convert SVG artwork or Figma node JSON into editable AXAML | [SVG & Figma Import](/guide/svg-and-figma) |
| Connect an AI agent over Streamable HTTP MCP | [Agent MCP Integration](/guide/agent-mcp) |
| Look up hotkeys, sample files, or common fixes | [Shortcuts](/reference/shortcuts) · [Samples](/reference/samples) · [Troubleshooting](/reference/troubleshooting) |

## How the Designer Works

AvaloniaStudio runs a bundled headless .NET 8 Avalonia host (`AvaloniaStudio.Previewer`) per open designer tab. When you open an `.axaml` or `.paml` file inside a Rider project:

1. The plugin extracts the platform previewer and connects to it over local TCP (`127.0.0.1`).
2. The previewer compiles/parses your markup via `AvaloniaRuntimeXamlLoader`, applies project styles and design-time data when available, and renders real Skia PNG frames.
3. Hit-test metadata maps every rendered control back to its exact UTF-16 offset in your AXAML document, enabling selection, drag handles, snapping, style inspection, and undoable edits without overwriting hand-written markup.
