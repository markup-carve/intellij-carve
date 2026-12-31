# Marketplace screenshots

The checked-in images are captures from a running sandbox IDE, listed in the order
of the JetBrains Marketplace listing. The listing itself has no caption field:

| File | Caption |
|------|---------|
| `live-preview.png` | Write Carve beside a live HTML preview. |
| `theme-dark.png` | Preview follows the IDE's dark theme. |
| `formatting-toolbar.png` | Format selected text from a floating toolbar. |
| `quick-fix.png` | Find markup problems and apply quick fixes. |
| `completion.png` | Complete local file paths as you write. |
| `export.png` | Export documents to HTML or PDF. |
| `document-graph.png` | See how your documents link to each other. |
| `highlighting.png` | Syntax highlighting covers Carve documents. |
| `import.png` | Convert Markdown and HTML into Carve. |
| `includes.png` | Preview and package documents with includes. |

## Capture them again

Start the sandbox with `./gradlew runIde`. `live-preview.png`, `theme-dark.png`
and `highlighting.png` show [sample.crv](../../examples/sample.crv); run
`carve fmt -w` on it first so that it uses the current spelling. For the others,
open a copy of [field-trip](field-trip/) as a trusted project so the preview can
resolve local includes. Enable LSP4IJ and make Node.js 20.19+ available for the
quick fix and completion shots. Open `trip.crv` and restore the original text after each shot.

| Save as | What to show |
|---------|--------------|
| `quick-fix.png` | Double the asterisks around “north pier” to introduce a Markdown error. Open intention actions on the warning and show `Convert to Carve syntax: *north pier*`. |
| `completion.png` | Delete the include path and type `ro`. Wait for the `route.crv` suggestion. Do not invoke completion yourself: it inserts a single match at once. |
| `export.png` | Right-click in the editor, right of the text, and keep **Export to HTML** and **Export to PDF** visible together. |
| `includes.png` | In split view, keep the include directive and the rendered “Walking route” list visible. Open the editor menu to show **Export Bundle (Document and Its Includes)**. |
| `import.png` | Open the sample from a neutral path such as `/tmp/field-trip`, since the Project view shows it. With `trip.crv` open, right-click right of the name `packing.md` and highlight **Import as Carve**. |
| `formatting-toolbar.png` | Open `checklist.crv` and drag over “shorebirds”. Move the pointer away from the text so that hover help does not cover the toolbar. |
| `document-graph.png` | Right-click in `checklist.crv` and choose **Show Document Graph**. Needs LSP4IJ and Node.js 20.19+. |

Use real IDE captures of at least 1200 × 760 pixels, as the Marketplace recommends. Check that the menus leave the relevant text visible
and crop out local paths and unrelated projects.

## Publish and verify

In the [listing](https://plugins.jetbrains.com/plugin/32204-carve) administration
page, set **Documentation** to https://markup-carve.github.io/carve/ and
**Issue tracker** to https://github.com/markup-carve/intellij-carve/issues.
Keep **Formatting** and add **Editor**, **Viewer**, and **Productivity**.
Under **Media**, upload the images in the order of the first table, light and dark
preview first. New uploads go to the end, so a changed order needs a new upload.
The listing leaves out `includes.png`, which is nearly the same as `export.png`.

After saving, check the public fields and image URLs with:

```sh
curl -fsSL https://plugins.jetbrains.com/api/plugins/32204 |
  jq '{docUrl: .urls.docUrl, bugtrackerUrl: .urls.bugtrackerUrl, tags: [.tags[].name], screenshots: [.screens[].url]}'
```

Check the published listing for the image order and captions.
