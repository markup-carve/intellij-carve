# Marketplace screenshots

The checked-in images are captures from a running sandbox IDE. Use these captions
when uploading them under **Media** on the JetBrains Marketplace listing:

| File | Caption |
|------|---------|
| `live-preview.png` | Write Carve beside a live HTML preview. |
| `theme-dark.png` | Preview follows the IDE's dark theme. |
| `highlighting.png` | Syntax highlighting covers Carve documents. |

## Capture the five remaining features

Start the sandbox with `./gradlew runIde`. Open a copy of [field-trip](field-trip/)
as a trusted project so the preview can resolve local includes. Enable LSP4IJ
and make Node.js 20+ available for the first two shots. Open `trip.crv` and
restore the original text after each shot.

| Save as | What to show | Marketplace caption |
|---------|--------------|---------------------|
| `quick-fix.png` | Double the asterisks around “north pier” to introduce a Markdown error. Open intention actions on the warning and show `Convert to Carve syntax: *north pier*`. | Find markup problems and apply quick fixes. |
| `completion.png` | Shorten the include path to `ro`. Invoke basic completion immediately after the “o” and capture the `route.crv` suggestion. | Complete local file paths as you write. |
| `export.png` | Right-click in the editor and keep **Export to HTML** and **Export to PDF** visible together. | Export documents to HTML or PDF. |
| `includes.png` | In split view, keep the include directive and the rendered “Walking route” list visible. Open the editor menu to show **Export Bundle (Document and Its Includes)**. | Preview and package documents with includes. |
| `import.png` | In the Project view, right-click `packing.md` and highlight **Import as Carve**. | Convert Markdown and HTML into Carve. |

Use real IDE captures. Check that the menus leave the relevant text visible
and crop out local paths and unrelated projects.

## Publish and verify

In the [listing](https://plugins.jetbrains.com/plugin/32204-carve) administration
page, set **Documentation** to https://markup-carve.github.io/carve/ and
**Issue tracker** to https://github.com/markup-carve/intellij-carve/issues.
Keep **Formatting** and add **Editor**, **Viewer**, and **Productivity**.
Under **Media**, lead with the split preview and add each missing feature once,
using the captions above.

After saving, check the public fields and image URLs with:

```sh
curl -fsSL https://plugins.jetbrains.com/api/plugins/32204 |
  jq '{docUrl, bugtrackerUrl, tags: [.tags[].name], screenshots: [.screens[].url]}'
```

Check the published listing for the image order and captions.
