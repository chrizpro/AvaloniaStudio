# Handoff — AvaloniaStudio

## Goal

A **WYSIWYG Avalonia AXAML designer** as a JetBrains Rider plugin (no standalone
app). Long-term scope: interactive canvas editing (drag/move/resize), property
panels, then animations and state machines — think Qt Design Studio for Avalonia.

## Architecture

Two components in this repo:

| Piece | Path | Role |
|---|---|---|
| Rider plugin (Kotlin, IJGP 2.20.1, Gradle 9.2, targets Rider 2025.3+ / sinceBuild 253) | `src/main/kotlin/com/avaloniastudio/` | Design `FileEditor` tab on `.axaml`/`.paml`, host lifecycle, canvas |
| Previewer host (.NET 8, Avalonia 12.1.6 headless+Skia) | `previewer/` | Parses AXAML via `AvaloniaRuntimeXamlLoader`, renders real Skia frames → PNG over TCP |

Protocol: `previewer/Protocol.cs` ⇄ `preview/PreviewProtocol.kt` — length-prefixed
JSON headers + optional binary payload. Host prints `PORT:<n>` on stdout at launch.

**Read `AGENTS.md` first** — it documents the build commands, the protocol, and
non-obvious gotchas (Microsoft-JDK build bug, RID-specific publish, LightEdit caveat).

## Verified ✅

- `dotnet build previewer` compiles; host renders correct Fluent-styled frames end-to-end.
- `./gradlew buildPlugin` → `build/distributions/AvaloniaStudio-0.0.1.zip` (~34 MB, previewer bundled inside jar).
- Plugin **loads in Rider 2026.3** (installed at `AppData\Roaming\JetBrains\Rider2026.3\plugins\AvaloniaStudio`; seen in `idea.log` "Loaded custom plugins").
- `FileEditor` interface API-compat confirmed against build 263 jars.

## Not yet verified ⚠️ (first task)

The Design tab has never actually been opened in the IDE (couldn't click the UI).
**Step 1: smoke test.** Open `samples/Gallery.axaml` inside a project → **Design** tab.

Expected: status "Starting preview…" → previewer extracts to
`%LOCALAPPDATA%\JetBrains\Rider2026.3\avalonia-studio\previewer\0.0.1\` →
`dotnet AvaloniaStudio.Previewer.dll` spawns → frame paints (~2s).

If it fails, check (in order):
1. Status text shown in the canvas (error surfaces there).
2. `Local\JetBrains\Rider2026.3\log\idea.log` for `com.avaloniastudio` / exceptions.
3. Whether the file was opened inside a real project — **LightEdit mode ignores
   FileEditorProviders entirely**.
4. Whether a stale `dotnet` previewer is wedged (kill and retry).

## Roadmap

1. **Smoke test + fix** (above).
2. **Canvas polish**: zoom controls, request coalescing (drop stale render seqs
   on the host), render on save vs. debounce, HiDPI scale handling edge cases.
3. **Interaction layer** — the protocol already needs extending:
   - Host side: `Avalonia.Headless.HeadlessWindowExtensions` exposes
     `MouseMove/MouseDown/MouseUp/KeyPress/KeyTextInput/SetRenderScaling` —
     forward Swing input events → host → re-render. This also gives *live*
     animation/interaction later for free.
   - Selection: hit-test in host (`topLevel.GetVisualsAt(point)` or renderer
     hit test) → return control bounds → plugin draws selection overlay.
4. **Editing**: property panel (name → AvaloniaProperty via reflection in host,
   or plugin-side XML PSI edits), two-way AXAML sync. Prefer editing through
   IntelliJ PSI/commands so undo works.
5. **Real-project fidelity**: today only `FluentTheme` is loaded. For project
   fidelity load the project's own `App.axaml` resources/styles (find via
   csproj/AvaloniaResource items) — or evaluate reusing
   `Avalonia.Remote.Protocol` + `Avalonia.Designer.HostApp` (the official
   previewer protocol, supports compiled bindings + full app styles).
6. Animations / state machines (later, as designed).

## Notes & known limitations

- Only `FluentTheme` is registered in the host `Application`; custom styles,
  `StyleInclude`, compiled bindings and `x:DataType`-dependent XAML will fail
  or mis-render until §5 is done. `x:Class` is regex-stripped pre-parse.
- Non-`Window` roots render in a chromeless `Window` on a white/light surface
  (headless has no transparency). `Window` roots use their own size/chrome.
- Publish is **win-x64 only** — add per-RID publishes + OS detection for x-plat.
- Jar contains ~105 MB of Skia PDBs; exclude `*.pdb` in `publishPreviewer` to slim.
- The user also has the official `avalonia-rider` plugin installed — its source
  (`github.com/ForNeVeR/AvaloniaRider`) is a great reference for the remote
  protocol and editor integration; both plugins coexist as editor tabs.
- `org.gradle.java.home` in `gradle.properties` points at a machine-local JDK —
  required on THIS machine (Microsoft JDK breaks `instrumentCode`); keep it
  machine-specific or move to `~/.gradle/gradle.properties` if repo goes shared.
