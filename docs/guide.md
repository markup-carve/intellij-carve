# intellij-carve

[![JetBrains Marketplace](https://img.shields.io/jetbrains/plugin/v/32204-carve.svg)](https://plugins.jetbrains.com/plugin/32204-carve)
[![Downloads](https://img.shields.io/jetbrains/plugin/d/32204-carve.svg)](https://plugins.jetbrains.com/plugin/32204-carve)
[![Build](https://img.shields.io/github/actions/workflow/status/markup-carve/intellij-carve/build.yml?branch=main)](https://github.com/markup-carve/intellij-carve/actions/workflows/build.yml)
[![License](https://img.shields.io/badge/license-MIT-green.svg)](../LICENSE)

Carve markup language support for JetBrains IDEs (IntelliJ IDEA, PhpStorm,
WebStorm, PyCharm, GoLand, RubyMine, Rider, and the rest of the family).

## Features

- **Syntax highlighting** via TextMate grammar (shared with
  [vscode-carve](https://github.com/markup-carve/vscode-carve)), with distinct
  table markers and fenced code bodies highlighted in the fence's own language
- **Language Server features** via the bundled
  [carve-lsp](https://github.com/markup-carve/carve-lsp) server (through
  [LSP4IJ](https://plugins.jetbrains.com/plugin/23257-lsp4ij)):
  - **Diagnostics** - Djot/Markdown migration warnings (with quick fixes) and
    semantic lint (broken cross-references, duplicate heading ids). The 0.1
    migration rules (`deprecated-*` and the other upgrade rules) run only with
    **Settings → Tools → Carve → Language Server → Lint upgrade mode** on.
  - **Completion** - context-aware suggestions
  - **Code folding** for headings, blocks, and other foldable regions
  - **Structure view + breadcrumbs** - a heading outline of the document
  - **Quick fixes / intentions** - convert Djot/Markdown delimiters to Carve
    (for example `**bold**` to `*bold*`, `_em_` to `/em/`)
  - **Hover** documentation
  - **Rename** refactoring
  - **Link updates on move and rename** - moving or renaming a file or folder in
    the Project view updates the links, images and includes that point to it, and
    the relative links inside a moved document. Needs LSP4IJ 0.30.3 or newer
  - **Reformat Code** (document formatting)
  - **Code lenses** - footnote reference counts
  - **Tab / Shift+Tab on list items** nest and un-nest the item through the
    server's `carve.listIndent` command, as one undo step. Elsewhere, and while
    the language server is not running, the keys keep their default indent and
    unindent.
- **Live preview** panel (split editor view), with scrolling in either pane synchronized to source lines (reverse sync pauses for expanded includes)
- **IDE theme sync** - preview follows dark/light mode
- **Code highlighting** in preview code blocks (highlight.js), with a copy button on each
- **Works offline** - the preview makes no network request of any kind
- **Export to HTML** and **Export to Markdown**
- **Import Markdown or HTML as Carve** - converts a `.md` or `.html` file to a `.crv` beside it
- **Export Bundle** - the document plus every file it includes, as a folder beside it
- **Formatting toolbar and shortcuts** - bold, italic, underline, strikethrough, highlight, inline code and links for the selected text
- **Live templates** for Carve's visual mnemonics (type `c` + `Tab`)
- **Comment and bracket support** - Comment with Line Comment toggles `%% `, Comment with Block Comment wraps the selection in `{%` and `%}`, and `()`, `[]` and `{}` are matched and closed as you type
- **File type** recognition for `.crv`

## Screenshots

**Live preview** - a split editor with Carve source on the left and the rendered HTML on the right:

![Split editor: Carve source on the left, rendered HTML preview on the right](../docs/screenshots/live-preview.png)

**Theme sync** - the preview follows the IDE's dark/light mode:

![Carve split live preview in dark theme](../docs/screenshots/theme-dark.png)

**Syntax highlighting** - via the shared Carve TextMate grammar, including the visual mnemonics, tables, captions, admonitions, and math:

![A .crv file with full Carve syntax highlighting](../docs/screenshots/highlighting.png)

A fenced code body is highlighted in the language its info string names - 65 of
them, from `js` and `python` to `latex` and `dockerfile`, plus `carve` for Carve
inside Carve. The list is carve-grammars' shared
[fence-language table](https://github.com/markup-carve/carve-grammars/tree/main/fence-languages),
the same one the other Carve editor grammars use. The language grammars come from
the IDE's own TextMate bundles, so a language the IDE ships no bundle for (`toml`,
`graphql` or `vue` in a stock IDE) keeps a plain body instead. A
fence inside a block quote also stays plain: its body lines carry the `> ` prefix.
A `csv` or `tsv` fence uses grammars this plugin bundles from carve-grammars, which
mark the separator, quoted fields and the header row.

One limit is worth knowing: inside a fence wider than three characters, a bare
three-character fence line ends the language highlighting for the rest of the body.
The block itself still runs to its own closer - only the coloring stops early.

## Requirements

- JetBrains IDE 2025.1+
- Java 17+
- [LSP4IJ](https://plugins.jetbrains.com/plugin/23257-lsp4ij) plugin — **optional**.
  The plugin loads with syntax highlighting, live preview, HTML export and live
  templates without it. Install LSP4IJ (from the Marketplace) to enable the
  language-server features below. Installing Carve from the Marketplace offers to
  install LSP4IJ alongside it.
- **Node.js** 20.19 or newer, set in **Settings | Tools | Carve**, configured as the IDE's
  local Node.js interpreter (when JavaScript support is installed), or on your `PATH`, for
  the language-server features (diagnostics, completion, folding, outline, code
  actions) — these also require LSP4IJ. Syntax highlighting, preview, and in-process diagnostics for files up to 50 KB
  work without Node.js or LSP4IJ; if Node.js is missing or older than 20.19, the plugin
  shows a notification and the LSP features stay disabled instead of failing.

## Installation

### From disk (manual)

1. Download the latest release from
   [GitHub Releases](https://github.com/markup-carve/intellij-carve/releases),
   or build it yourself (see [docs/development.md](../docs/development.md)).
2. In your IDE: **Settings → Plugins → ⚙️ → Install Plugin from Disk**.
3. Select the `intellij-carve-*.zip` file (in `build/distributions/` if built locally).
4. Restart the IDE.

## Usage

1. Open any `.crv` file - the editor opens in split view (source + preview).
2. Click a relative or `file:` link in the preview to open a file inside the project in its IDE editor. A `.crv#heading` link opens at that heading. Links outside the include root are blocked. The preview updates live as you type. While the caret sits on a line holding only a list marker (`- `, `1. `, `- [ ] `), it keeps the last render, so a new item does not flash folded into the one above. It catches up once the line gets content, the caret leaves it, or the editor loses focus.
3. Right-click for **Export to HTML**.
4. Press `Ctrl+Shift+D` to toggle the Carve preview tool window.

## Importing Markdown and HTML

Right-click a `.md` or `.html` file in the Project view, or open it and use
**Tools > Import as Carve**. The bundled engine converts it (`markdownToCarve` / `htmlToCarve`),
formats the result the way `carve fmt` would, writes a `.crv` file with the
same base name beside it, and opens it. If that file already exists, the plugin
asks before overwriting it. The action is only shown for `.md`, `.markdown`,
`.html` and `.htm` files.

When LSP4IJ is installed, the plugin tells the language server to hide its own
*Export as Markdown/HTML* source actions (`exportActions: false`), so export is
not offered twice next to the plugin's export actions.

## Formatting Text

Select text to get a floating toolbar with **Bold**, **Italic**, **Underline**,
**Strikethrough**, **Highlight**, **Inline Code** and **Link**. The same actions are under
**Format Carve Text** in the editor's context menu, where they also work on the word at the caret.

| Action | Shortcut | Writes |
|--------|----------|--------|
| Bold | `Ctrl+B` (`⌘B`) | `*text*` |
| Italic | `Ctrl+I` (`⌘I`) | `/text/` |
| Underline | | `{_text_}` |
| Strikethrough | | `{~text~}` |
| Highlight | | `{=text=}` |
| Inline Code | | `` `text` `` |
| Link | | `[text]()`, or `[](url)` when a URL is selected |

Running a style on text that already has it removes it. Inside a word, or when the text contains
the marker itself, bold and italic use the braced form (`un{*believ*}able`), because the short form
would stay plain text there. A selection over several lines is formatted line by line, and list,
quote and heading markers are left out.

The two shortcuts apply only while text is selected in a `.crv` file. Without a selection, `Ctrl+B`
is still **Go to Declaration**. Assign keys to the other actions under **Settings → Keymap → Carve**.
To hide the toolbar, use the menu at its right end.

## Live Templates

Type a prefix and press `Tab` to expand:

| Prefix | Expands to |
|--------|------------|
| `ch1`-`ch6` | Headings |
| `cb`, `ci`, `cbi` | Bold `*…*`, italic `/…/`, bold-italic `/*…*/` |
| `cu`, `cs`, `chl` | Underline `{_…_}`, strike `{~…~}`, highlight `{=…=}` |
| `csup`, `csub`, `cc` | Superscript `{^…^}`, subscript `{,…,}`, inline code |
| `clink`, `cimg` | Link, image |
| `cref`, `cwiki` | Cross-reference `</#id>`, implicit heading ref `[Heading][]` |
| `ccode`, `cquote`, `chr` | Fenced code block, blockquote, thematic break |
| `cul`, `col`, `ctask`, `ctable` | Lists and table |
| `cdiv` | Div / admonition `::: name` |
| `cmath`, `cmathb` | Inline / display math |
| `ccomment`, `ccommentb`, `cfront` | Line comment, block comment, frontmatter |

## Preview Rendering

Configurable via **Settings → Tools → Carve**:

- **carve-js (default)** - the bundled `@markup-carve/carve` renderer runs on
  GraalJS. No dependencies required.
- **carve-php (PHP CLI)** - renders via
  [markup-carve/carve-php](https://github.com/markup-carve/carve-php). Requires
  PHP and `composer require markup-carve/carve-php` in your project; uses
  `vendor/bin/carve` when present. Without that command it calls the library
  directly, which works with carve-php 0.1 and with 0.2.1 or newer, but not
  with 0.2.0. carve-php 0.2.4 needs the PHP extensions `ctype` and `mbstring`. When the preview resolves includes, a
  document that has any is still drawn by carve-js, because carve-php cannot
  resolve the includes of unsaved text.

### Offline, and no outbound requests

The preview loads nothing from the internet. highlight.js, Chart.js, MathJax and
Mermaid ship inside the plugin and are read from disk, so code colours, charts,
math and diagrams render the same on a plane as on a desk - and opening a `.crv`
file never tells anyone that you did.

| Package | Version | Licence |
| --- | --- | --- |
| [highlight.js](https://github.com/highlightjs/highlight.js) (+ its github / github-dark themes) | 11.9.0 | BSD-3-Clause |
| [Chart.js](https://github.com/chartjs/Chart.js) | 4.5.1 | MIT |
| [MathJax](https://github.com/mathjax/MathJax) | 3.2.2 | Apache-2.0 |
| [Mermaid](https://github.com/mermaid-js/mermaid) | 11.17.2 | MIT |

Each package's licence text ships beside its files in
`src/main/resources/preview-assets/`, and the versions and provenance are
recorded in `preview-assets/VENDOR.md`.

*Export to HTML is deliberately different*: an exported file is meant to be
opened and shared anywhere, so it cannot point at a path on the machine that
produced it. It inlines highlight.js, the Carve grammar and the light theme
(about 230 KB), so code blocks, Carve fences and `{.diff}` fences look the same
as in the preview with no network. A document with a chart also gets Chart.js
inlined (about 200 KB). MathJax is still linked from a CDN.

### Raw HTML and scripts

The preview treats document markup as untrusted. By default `=html` blocks and
`{=html}` spans show as escaped source, and a
Content Security Policy lets only the plugin's own scripts run: no `<script>`,
inline event handler, frame or plugin object from the document executes, even
when raw HTML is shown. Links to web pages open in the system browser; the
preview never navigates away from the document.

To see raw HTML rendered, turn on **Settings → Tools → Carve → Preview Security →
Render raw HTML in trusted projects**. It applies only in a project the IDE
trusts, and scripts stay blocked. HTML export is unaffected and always keeps
raw HTML, since the exported file is the author's own output. A custom carve-php
converter script cannot take the flag; it runs with `CARVE_SAFE=1` in its
environment instead, and the policy still keeps any script it lets through from
running.

### Copying code

Every code block carries a copy button next to its language name. It copies
through the IDE, so the text lands on the same clipboard the editor pastes from,
and the button turns green (or red) for a moment so a copy that did not happen
is never silent.

### Container recipes

`::: name` is core syntax that is always on, and a word with no registered
handler renders as a generic `<div class="name">`. The preview ships the
[carve-css](https://github.com/markup-carve/carve-css) recipes layer, so those
constructs are styled here without any configuration:

```
::: tree
- src/
  - parser/
    - blocks.crv
- tests/
:::
```

renders as a drawn tree rather than a bare nested list. Also covered:
`::: cards`, `::: columns`, `::: gallery`, `::: steps`, `::: aside`,
`::: scroll`, `::: wide`, `{.lead}` on a paragraph, `[text]{.badge}`, and table
modifiers including per-row status (`{.ok}`, `{.warn}`, `{.fail}` on a row's
closing pipe).

Add `{.scroll}` above a long code fence or code include to keep it to 25 lines
with vertical scrolling. Set `--carve-scroll-lines` or
`--carve-scroll-max-height` on the block to choose a different height. Printed
pages show the full block. Task lists and ordered lists written with `1)` also
retain their authored markers in the preview.

Several take a `data-*` attribute instead of a second class - `data-guides`,
`data-columns`, `data-tone` - and every value resolves through a `--carve-*`
custom property, so your own preview CSS can retune one without overriding a
selector.

### Custom preview CSS

Style the preview with your own CSS. It is injected **last** - after the
built-in styles and after the carve-css layers above - so rules of equal
specificity override both (the built-in type-specific and dark-mode rules use
higher specificity - match it or use `!important` to win).

Sources are concatenated in this order (last wins):

1. `carve-preview.css` next to the open file
2. `carve-preview.css` in the project root, or `.carve/preview.css`
3. the **Custom CSS file** set in *Settings → Tools → Carve → Preview Styling*

Example `carve-preview.css`:

```css
body { font-family: Georgia, serif; }
.admonition.note { background: #eef; }
```

## Includes

A `{{ path }}` directive pulls another Carve file into this one (spec PART 9
&sect; 19). The bundled language server resolves them, which gives you
go-to-definition from the directive into the included file, path completion as
you type one, the child file's headings in the Structure view, and a warning
where a target does not resolve - instead of a line that looks like ordinary
prose.

Configurable under **Settings → Tools → Carve → Includes**:

| Setting | Values | Default | What it does |
| --- | --- | --- | --- |
| Resolve includes | In trusted projects / Always / Never | In trusted projects | Follows the IDE's project trust. An untrusted project resolves nothing, which is what &sect; 19 asks for. |
| Containment root | a folder, or empty | empty | No include may resolve outside this folder. Empty means the project root, falling back to the document's own directory - never the IDE's working directory. |

Both are read by the language server when it starts, so changing either
restarts it.

### Export Bundle

Right-click a `.crv` file and choose **Export Bundle (Document and Its
Includes)**. The plugin writes the document and every file it reaches into a
`<name>.bundle` folder beside it, laid out relative to the containment root so
the directives keep resolving inside the copy. Targets it could not read are
reported by name rather than silently left out.

This is the shape for "send it to a colleague who will keep editing it": the
`{{ }}` directives survive, so what arrives is still a document rather than one
long file.

The files are copied, not merged. To merge them, **Export Self-Contained Carve**
writes the document as one `.crv` file with every include expanded, and
**Copy as a Single Document** puts the same text on the clipboard. An include
that did not expand, such as a missing file or section, stays a directive, and
both actions name it and the reason. When one file would render differently,
as when two files each define the footnote `[^1]`, both refuse and write
nothing. The preview expands includes as well.

## About Carve

[Carve](https://github.com/markup-carve/carve) is a lightweight markup language
for documents and the web that builds on Djot with inline delimiters that look
like their output (`/italic/`, `*bold*`, `{_underline_}`, `{~strike~}`,
`{=highlight=}`) - plus a Markdown-like reading flow.

## Development

Building, the bundled renderer, grammar updates, and the release process are
documented in [docs/development.md](../docs/development.md).

