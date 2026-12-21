# intellij-carve

[![JetBrains Marketplace](https://img.shields.io/jetbrains/plugin/v/32204-carve.svg)](https://plugins.jetbrains.com/plugin/32204-carve)
[![Downloads](https://img.shields.io/jetbrains/plugin/d/32204-carve.svg)](https://plugins.jetbrains.com/plugin/32204-carve)
[![Build](https://img.shields.io/github/actions/workflow/status/markup-carve/intellij-carve/build.yml?branch=main)](https://github.com/markup-carve/intellij-carve/actions/workflows/build.yml)
[![License](https://img.shields.io/badge/license-MIT-green.svg)](LICENSE)

Write, preview, check, and export Carve documents in JetBrains IDEs. The plugin is free, open source, and works offline for editing, preview, and built-in checks. Plugin version 0.2.3 targets JetBrains IDE 2025.1 and later. See the [Carve documentation](https://markup-carve.github.io/carve/) for the markup language.

## Features

- Status bar word and character counts for the rendered text of the current `.crv` document or selection, with estimated reading time in the tooltip.
- Syntax highlighting and live preview. The TextMate grammar reads Carve 0.2 source (root scope `source.carve`), and preview, export, import and the bundled language server run on the Carve 0.2 engine (carve-js and carve-lsp).
- The preview enables the standard 0.2 extensions it can draw (details, spoiler, tabs, code groups, list tables, math, mermaid, charts, `:cite[...]` citations with a `references` list, `:term[...]` glossary links, `:index[...]` entries and SVG `img` fences drawn as images) and links bare URLs. The `cwiki` template writes the 0.2 heading reference `[Heading][]`.
- Import and export commands.
- In-process diagnostics for Carve files up to 50 KB, even without Node.js or LSP4IJ. Larger files skip fallback diagnostics; LSP4IJ with Node.js provides diagnostics at any size, quick fixes, completion, and navigation.
- With LSP4IJ, right-click in a Carve editor and choose **Show Backlinks** or **Show Document Graph**. In **Carve Links**, press Enter or double-click to open a document or jump to the source occurrence of a backlink or graph edge. With older servers, resolved graph edges open their targets and other links use a text search in the source. Run the action again to refresh.

## Install

Install [Carve from JetBrains Marketplace](https://plugins.jetbrains.com/plugin/32204-carve). Install LSP4IJ to enable language server features.
The language server needs Node.js 20 or newer. It uses the executable set under **Settings | Tools | Carve**, then the IDE's configured local Node.js interpreter when JavaScript support is installed, then `node` on `PATH`.

## Usage

Use the editor toolbar to show the editor, preview, or both. The IDE remembers your choice per file. In **Settings → Carve → Preview layout**, stack the preview below the editor or change the project zoom. The toolbar also adjusts zoom from 50% to 300%. Click the percentage to reset it. With focus in the split editor, use **Ctrl+Alt+=**, **Ctrl+Alt+-**, or **Ctrl+Alt+0** to zoom in, zoom out, or reset.

Paste rich HTML to import it as Carve, or paste tab-separated spreadsheet rows to make a table with the first row as headers. Undo once to restore the plain text. Inside fenced code, paste keeps the IDE default. Paste an image or drop an image file to copy it beside the document and insert a relative image link. Change the default `images/` folder under **Settings → Tools → Carve → Paste and Drop**. Existing files are preserved.

Open a `.crv` file to edit beside its live preview. Right-click a Markdown or HTML file in the Project view and choose **Import as Carve** to create a `.crv` file beside it. Click a local link in the preview to open a file inside the project in the IDE; a `.crv` link with a heading fragment moves to that heading. Links outside the project root remain blocked. Scrolling either pane moves the other to the nearest source block when the renderer provides source lines. Reverse sync pauses for expanded includes, whose rendered lines do not identify positions in the open file.

### Export to PDF

Right-click a Carve file in the editor and choose **Export to PDF**. The plugin uses `crv2pdf` when installed, preserving its print layout. If `crv2pdf` is unavailable, it renders the same standalone page as **Export to HTML** and prints it with an installed Chrome, Chromium, or Edge browser. Set either executable path under **Settings | Tools | Carve | PDF Export** if automatic discovery does not find it. The export reports command failures and missing tools in an IDE notification.

## Marketplace listing

The [Marketplace listing](https://plugins.jetbrains.com/plugin/32204-carve) should link to the [Carve documentation](https://markup-carve.github.io/carve/) and the [issue tracker](https://github.com/markup-carve/intellij-carve/issues). Set the listing tags to **Formatting**, **Editor**, **Viewer**, and **Productivity**. The screenshot captions and source files are listed in [docs/screenshots/README.md](docs/screenshots/README.md). Marketplace links, tags, and media are edited in the listing administration page; the plugin archive does not publish those fields.

## Documentation

- [Carve documentation](https://markup-carve.github.io/carve/)
- [Setup and full guide](docs/guide.md)
- [Documentation index](docs/README.md)
