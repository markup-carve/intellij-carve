# Changelog

All notable changes to the Carve plugin for JetBrains IDEs are documented here.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.2.4] - 2026-12-31

This release adds formatting shortcuts, paste conversion and link updates on rename to the Carve editor, and the colors in the editor are much closer to what the preview renders.

### Breaking

- The preview, the exports and **Copy as a Single Document** read at most 1,000 includes per document, refused ones counted too. Later ones stay as written. Split a larger document (#396).

### Fixes

- The editor colors Carve in light and dark themes, including heading text, `:::` blocks, attributes, mentions, tags and includes, and leaves text such as `/usr/local/` plain. The colors have their own entries under **Settings | Editor | Color Scheme | Carve** (#416).
- List, heading and quote markers get their color only where the preview shows a list, heading or quote. This covers `=` headings, items below a `+` line or a quote, `:::` blocks inside items, indented code fences, and fences and tables inside definitions (#387, #411, #413, #415).
- A backtick without its partner, a `#` or `|` inside a paragraph, and `^` lines that caption nothing stay plain. Code spans that run over several lines, task boxes of numbered items and markers of nested items are colored (#419).
- Headings below a list keep their color, and the text of an indented heading has the heading color, also inside nested list items (#420, #421, #422).
- Lines below a heading in an item, a quote or a description have the colors of the preview, and so do list markers with several attribute blocks and the blocks behind them (#423).
- Tab and Shift+Tab nest items like `a. one` and `iv. two`, and items between `~~~` lines, which are text in Carve 0.2 (#419).
- Very long attribute values, table rows and lines with thousands of list markers no longer remove a file's colors (#404, #414). The more exact colors take longer to compute in long files. Most of that work runs in the background.
- **Export to HTML** and the PDF export through a browser draw charts, and a chart that cannot be drawn shows its source. A `::: chart` block that also holds text keeps that text (#407).
- When a conversion fails, **Export to HTML**, **Export to Markdown** and the PDF export show the error and leave an existing file alone (#405).
- The carve-php renderer works with carve-php 0.2 and with large documents, and the preview of a saved file uses it unless the document has includes (#406, #408).
- **Export Self-Contained Carve** and **Copy as a Single Document** refuse to merge files when the result would render differently, for example when two files define the same footnote. They list every include that did not expand, with the reason (#403).
- **Export Bundle (Document and Its Includes)** no longer leaves missing files out of its report on a slow computer (#396).
- Bare web addresses keep closing parentheses and `#fragments` that belong to them (#411).
- Text styles work on items that start with a bare dot, scroll sync no longer jumps to footnotes at the end of the page, and includes no longer get a "no resolver" warning when the language server is off (#404).
- With LSP4IJ, go to definition, find references and rename follow included files and numbered cross-references the way they render (#394).
- In the preview, `::: steps` counts from the number its list starts at instead of 1. The preview now uses the carve-css 0.2.3 styles (#396).

### Improvements

- Format selected text as bold, italic, underline, strikethrough, highlight, inline code or a link from the selection toolbar or the context menu. Ctrl+B and Ctrl+I work on a selection (#393).
- Moving or renaming a file or folder updates the links, images and includes that point to it, and the relative links inside a moved document. This needs LSP4IJ 0.30.3 or newer (#394).
- Pasted HTML becomes Carve, also inside a word, spreadsheet cells become a table, and pasted or dropped images are saved beside the document. The fonts and colors that browsers add to a copy are left out, and code copied from another editor stays text (#386, #408).
- Switch each file between editor, preview and both, stack the panes, and zoom the preview (#385, #397).
- **Show Backlinks** and **Show Document Graph** list the links between your documents and open them at their source. Both need LSP4IJ (#384, #391).
- Carve code blocks in the preview are colored by carve-grammars 0.2.11: headings, list markers, tables and includes follow the engine, and lines with many list markers or attribute blocks stay fast (#396).
- The preview, the exports and **Import as Carve** use carve-js 0.2.5, which also fixes a denial of service in the HTML parser ([GHSA-wp8c-jm64-5g84](https://github.com/advisories/GHSA-wp8c-jm64-5g84)) (#396).
- The bundled language server is carve-lsp 0.2.5 and needs Node.js 20.19 or newer. On an older version the plugin names the version it found, and the language server stays off (#396).
- The plugin description says that the plugin is free and what works offline (#383, #399).

**Full Changelog**: https://github.com/markup-carve/intellij-carve/compare/0.2.3...0.2.4

## [0.2.3] - 2026-12-19

Carve 0.2.3 highlights attribute blocks on fence and div openers, keeps code fences inside their list items and quotes, and moves the preview, export and checks to the Carve 0.2.3 engine.

### Fixes

- The editor highlights fence and div openers that end in an attribute block (`` ```python {#setup .wide} ``, `::: warning {#up}`), and their attributes. Fences with further info words, indented or longer closers, and divs inside block quotes follow the same rules (#371, #374).
- Code fences inside list items and block quotes end where their owner ends: a dedented line or a sibling item closes them, a quoted closing fence is recognized, and blank lines inside the fence stay code (#376).

### Improvements

- Built on Carve 0.2.3: preview, export and import apply attribute blocks on fence and div openers, and the eight style lint rules are off by default. Preview highlighting uses carve-grammars 0.2.9, which colors attribute blocks on fence and div openers (#373, #380).
- The bundled language server is carve-lsp 0.2.4. Table actions insert, delete and move rows and columns, set column alignment and sort rows by a column. Fragment links follow render order, and references, rename and cross-reference targets follow the engine (#377, #378).

**Full Changelog**: https://github.com/markup-carve/intellij-carve/compare/0.2.2...0.2.3

## [0.2.2] - 2026-12-15

Carve 0.2.2 adds built-in diagnostics without Node.js and keeps the editor and preview in sync as you scroll.

### Fixes

- The status bar counts words in separate table cells, definitions, and captions independently (#370).
- The language server can use the IDE's configured Node.js interpreter (#359).
- Heading hover shows the current syntax, and the import action keeps a consistent name (#365).
- GitHub releases include the plugin ZIP for manual installation (#347).

### Improvements

- Built on Carve 0.2.2 with the matching renderer and language server, plus carve-grammars 0.2.5 for preview highlighting (#366).
- The preview uses carve-css 0.2.2 styles (#367).
- See diagnostics without Node.js and check the rendered word count in the status bar (#360, #363).
- Scroll the preview to move the editor and open local links inside the project directly in the IDE (#361, #362).
- Preview and import reuse the JavaScript engine and compiled bundle for faster repeat operations (#358).
- The guide explains flattening and include expansion, and the plugin description covers offline features (#348, #364).

**Full Changelog**: https://github.com/markup-carve/intellij-carve/compare/0.2.1...0.2.2

## [0.2.1] - 2026-12-13

- Update the independent editor grammar and preview highlighter to the exact Carve 0.2.1 arrow and comparison runs. Invalid longer runs remain plain (#343).
- Bundle the 0.2.1 renderer, Markdown and HTML importers, and language server; refresh the pinned 0.2.1 spec examples and editor token snapshots (#343).
- Refresh the vendored preview highlighter to [carve-grammars v0.2.3](https://github.com/markup-carve/carve-grammars/releases/tag/v0.2.3). It scopes exact arrows beside operator characters and leaves refused long runs plain (markup-carve/carve-grammars#1090, markup-carve/carve-grammars#1091, markup-carve/carve-grammars#1092, markup-carve/carve-grammars#1094, markup-carve/carve-grammars#1095).
- Pin the published vscode-carve v0.2.2 grammar for upstream editor checks (#345).

**Full Changelog**: https://github.com/markup-carve/intellij-carve/compare/0.2.0...0.2.1

### Fixes

- The language server no longer starts on Node.js older than 20, which the bundled carve-lsp needs; every file's analysis failed with `text.isWellFormed is not a function`. The plugin now names the found version and points to **Settings | Tools | Carve** instead (#342).

## [0.2.0] - 2026-12-04
The plugin reads, previews and edits documents as Carve 0.2.

### Breaking

- Preview, export, import and the bundled language server run on the Carve 0.2 engine (carve-js and carve-lsp 0.2). Carve 0.1 source can read differently; `carve upgrade` rewrites it (#307, #308, #310).
- The grammar's root scope is `source.carve`, as in carve-grammars and vscode-carve (#309, #310).
- The preview renders 0.2 citations, written `:cite[key]` with a references directive; `[@key]` and `[[Heading]]` are text. A heading reference is `[Heading][]`, which the `cwiki` template now writes (#310, #311).
- The `cu`, `cs` and `chl` live templates insert braced `{_x_}`, `{~x~}` and `{=x=}`, since Carve 0.2 reads a bare `_x_`, `~x~` or `=x=` as text. The guide and the color settings demo use the same spellings (#322).

### Fixes

- A table row that ends in a `%%` comment is highlighted as a row (#312).
- A line of many unclosed inline openers highlights in linear time instead of rescanning the line for each opener (#312).
- Preview headings have their permalinks and heading-reference classes again (#313).

### Improvements

- The preview renders image fences (`imgFence`) (#313).
- A **Lint upgrade mode** setting in the Language Server group runs the 0.1 migration rules and offers their quick fixes, for moving a 0.1 document to 0.2 (#323).
- The Plugin Verifier also checks IntelliJ IDEA 2026.3.
- Snippet definitions (`{$name}: value`) and uses (`{{ $name }}`) are highlighted (#333).
- Leaf extension lines (`::youtube[ID]{width=640}`) and glued div names (`:::note`) are highlighted, and the preview renders them (#334, #335).


**Full Changelog**: https://github.com/markup-carve/intellij-carve/compare/0.1.20...0.2.0

## [0.1.20] - 2026-11-26

The bundled language server no longer keeps a CPU core busy in large workspaces.

### Fixes

- The bundled language server is carve-lsp 0.1.17. It no longer keeps a CPU core busy while a large workspace is open: workspace diagnostics are sent once and then only when something changes, so the IDE re-requesting them no longer loops at full CPU (markup-carve/carve-lsp#668).
- Position lookups in the language server no longer slow down with file size, so indexing, links and highlights stay fast in large documents (markup-carve/carve-lsp#668).

**Full Changelog**: https://github.com/markup-carve/intellij-carve/compare/0.1.19...0.1.20

## [0.1.19] - 2026-11-12

The editor follows the Carve 0.1.14 readings, documents export to PDF, and preview colors come from the shared Carve palette.

### Fixes

- Captioned `{.diff}` fences show tinted add and remove rows in the preview and HTML export (#295).
- Carve fence captions use the updated marker and text colors from carve-grammars (#295, #297).
- The thematic break live template inserts `***` instead of `---`, which opens frontmatter on a first line, and the table template writes native `|=` header cells (#298).
- A glued header cell attribute block (`|={.num}`) highlights as attributes instead of an unquoted value (#305).

### Improvements

- Highlighting follows the Carve 0.1.14 readings: braced cell alignment (`|={>}`, `|{> .num}`), two spaces after a letter or roman dot marker, and the other wave rulings (#299).
- Carve documents export to PDF, also from read-only source folders (#302).
- The preview and HTML export use the shared Carve light and dark palette (#294) and carve-css 0.1.10 (#300, #306).
- The preview engine is carve-js 0.1.17, which parses and renders faster, and the bundled language server is carve-lsp 0.1.16 on the same engine (#305, #306).

**Full Changelog**: https://github.com/markup-carve/intellij-carve/compare/0.1.18...0.1.19

## [0.1.18] - 2026-10-26

Task lists show progress and blocked states in the editor and preview, and table markers have clearer colors.

### Fixes

- Closing a preview during rendering no longer lets pending copy and theme callbacks act on the closed panel (#287).
- Completed task boxes show a checkmark and align with list text in light, dark, and high contrast themes (#288).

### Improvements

- Table boundaries, headers, alignment markers, and spans have separate editor colors that can be changed in settings (#289).
- Progress `[/]`, blocked `[!]`, and open alias `[_]` task items are colored in the editor and shown in the preview and exported HTML (#290).

**Full Changelog**: https://github.com/markup-carve/intellij-carve/compare/0.1.17...0.1.18

## [0.1.17] - 2026-10-24

The preview now shows scrollable code blocks and follows the published Carve 0.1.12 engine and grammar rules.

### Fixes

- Ordered lists with `)` delimiters keep their matching markers, and task checkboxes align with their text (#284).
- Preview and language server rendering follow the current table span, wrapped attribute, and continuation marker rulings.

### Improvements

- Code blocks marked `.scroll` stay within a chosen height in the preview and scroll vertically; captions remain visible, and printing shows the full block (#284).
- Carve fences use the latest published grammar scopes.

**Full Changelog**: https://github.com/markup-carve/intellij-carve/compare/0.1.16...0.1.17

## [0.1.16] - 2026-10-24

### Fixed

- Marketplace rejected 0.1.15 because an internal IntelliJ API call was flagged by 2026.x IDEs. The LSP4IJ availability check now uses the plugin class loader instead (#281).
- The settings panel no longer loads LSP4IJ code when that optional plugin is unavailable, fixing compatibility with IntelliJ IDEA 2026.1 (#281).

## [0.1.15] - 2026-10-23

### Changed

- The preview's `carve` fence grammar moves to carve-grammars 0.1.19 (#275). Definition lists in those fences highlight below paragraph lines, in footnote bodies and after a leading blank line. A list after a leading blank line no longer leaves the fence unhighlighted or stalls the preview.

### Fixed

- The plugin uses no internal IntelliJ Platform or LSP4IJ API, which the JetBrains Marketplace requires. It refused 0.1.12, 0.1.13 and 0.1.14 for it, so this release carries their changes to the Marketplace, where 0.1.11 was the last listed version. Tab, Shift+Tab, Enter and the preview tool window behave as before (#274).

## [0.1.14] - 2026-10-23

### Changed

- The language server bundle moves to carve-lsp 0.1.14, and the preview and the server to carve 0.1.13 (#273). The preview renders the Carve 0.1.11 rulings, including the `+` continuation rules, region includes and CSV or TSV includes as tables. The preview's `carve` fence grammar comes from carve-grammars 0.1.18.
- With carve-lsp 0.1.14, `.carverc.json` settings such as `format.alignTables` apply next to the plugin's own settings, and Tab and Shift+Tab keep a `+` on the moved item's marker column.
- The bundled language server is built from an exact npm pin of carve-lsp and checked against it in CI, so the server inside the plugin is byte for byte the carve-lsp release it names (#267).

### Fixed

- A `+` is colored as the continuation marker only where it attaches the next block, following the relative rule of Carve 0.1.11: at an open item's, description's, note's or quote's column, or right after a block opener on its line. A refused `+` stays text, and glued quote prefixes (`>+`, `>>+`, `> >+`, `>> +`) are text (#270).
- Braces after an escaped bracket, an escaped link closer or a non-link parenthesis stay text instead of an attribute block (#265).

### Added

- `csv` and `tsv` fence bodies are highlighted: separators, quoted and unquoted fields, doubled quotes and the header row (#268, #269).
- From carve-lsp 0.1.14: *Convert to pipe table* and *Convert to CSV table* code actions, quick fixes for a refused `+`, a misplaced list marker or description separator and a near-miss attribute key, lint findings from included files at their include directive, and include completion for regions and code languages.

## [0.1.13] - 2026-10-15

### Changed

- The language server bundle moves to carve-lsp 0.1.12, and the preview and the server keep carve 0.1.11. Enter after a `:::` or code fence opener is unchanged: the plugin already places the caret and the line ending itself (#258), so the server's new closer shape for other clients does not reach it (#263, markup-carve/carve-lsp#555, markup-carve/carve-lsp#559).

### Fixed

- The language server keeps running when the IDE refuses one of its capability registrations, instead of exiting (markup-carve/carve-lsp#556).
- In the preview, a ```` ```carve ```` sample holding a closed code fence longer than 32 KB is highlighted up to that fence's closer, instead of as code to the end of the sample. The preview's carve grammar is vendored from carve-grammars 0.1.16 (markup-carve/carve-grammars#713, #263).

## [0.1.12] - 2026-10-14

### Security

- The preview no longer runs document markup (#256). `=html` blocks and `{=html}` spans show as escaped source unless **Render raw HTML in trusted projects** is on, a Content Security Policy limits script execution to the plugin's own nonce'd scripts, the clipboard bridge only answers the page's copy buttons, and the preview opens web links in the system browser instead of navigating away. HTML export is unchanged.

### Added

- Fenced code highlighting covers 65 languages from the shared grammar table (#240). Languages missing from the IDE's TextMate bundles keep plain code bodies.
- Tab and Shift+Tab move list items when the bundled language server supports the list command (#248).
- The preview holds its last render while the cursor sits on an unfinished list marker (#246).
- Comment with Line Comment toggles a `%% ` prefix and Comment with Block Comment wraps the selection in `{%` and `%}` (#257).
- `()`, `[]` and `{}` are matched at the caret and close as you type. Emphasis delimiters do not auto-close (#257).

### Changed

- The preview and language server bundle carve 0.1.11 and carve-lsp 0.1.11 (#254). The offline preview assets use carve-grammars 0.1.15 (#255, #261), which highlights a footnote body inline and keeps an escaped character from opening the next construct in `carve` fences.
- The vendored stylesheet moves to carve-css 0.1.6 (#242, #252).

### Fixed

- A long line of bare openers that ends in a matching closer no longer stalls highlighting: a bare run no longer tries to open another run of its own delimiter, which the engine never does either (#260). `/a ` repeated 2000 times and then `b/` took about 6 seconds to tokenize and now takes about 0.1.
- Long lines full of unclosed emphasis or critic openers no longer stall highlighting: each opener checks for a closer on its line before the expensive scan (#259). `{*a {/b ` repeated 400 times took about 30 seconds to tokenize and now takes well under one.
- List, caption and lone `+` marker lines directly after a paragraph are highlighted as paragraph text, the way the engine renders them (#259). A list item keeps its lazy lines, so a marker after one still opens a sibling item, and a `^ ` line after a heading or inside a list item is text.
- Lists, description lists and `:::` containers behind `> ` are highlighted (#259).
- A table row needs its closing pipe, top level and behind `> `: `| a | b` is paragraph text (#259).
- A `::: note Title` opener with a free-text title is highlighted like its closer (#259).
- A fenced code block behind `> ` scopes the body's `>` as a quote marker and highlights the body in the fence's language (#259).
- A fence whose language holds punctuation (`c++`, `c#`, `f#`, `asp.net`, `text/html`) is recognized, so its body no longer gets block marker colors and the fence state no longer inverts for the rest of the document (#257).
- Marker colors stay out of `%%%` comment bodies, front matter and fenced code inside a block quote (#257).
- List markers, ordered markers and a lone `+` directly after a paragraph line are left as text, as the parser reads them. Inside a list they are still colored (#257).
- Table pipes are colored only on a row with both an opening and a closing pipe, and a `+ ... |` row only after a table row (#257).
- Enter after a `:::` container or code fence opener leaves the caret on the new body line instead of after the inserted closer (#258), and a quoted opener (`> ::: note`) puts the caret after the `> ` lead. The plugin now sends carve-lsp's on-type request itself and places the caret, in place of LSP4IJ's handler.
- Quote previews and HTML exports preserve paragraph spacing and align attribution with the quote body (markup-carve/carve-css#32).
- Closing the preview disposes its editor resources through the IDE's lifecycle (#250).

## [0.1.11] - 2026-10-08

### Changed

- The renderer and language server bundle carve-js 0.1.10 (#233). Both bundles are built from one revision, so the preview and the diagnostics run the same engine. Measured against markup-carve/carve `main`: the 0.1.9 bundles rendered 21 of 2225 corpus documents differently from the reference and the 0.1.10 bundles render none, so cross-reference, heading-id, table row-group and colon-fence metadata documents render in the preview and the HTML export the way the spec says.
- **The language server reports a cross-reference whose target differs only in case** (#233). `</#getting-started>` against a heading whose id is `Getting-Started` renders as its own literal source text; carve-js 0.1.9 reported nothing for it, so the IDE showed the literal text with no diagnostic.

### Fixed

- **A block quote reads at document contrast, with its attribution aligned to the
  body** (#235). The preview and the HTML export carried the quote rules from
  carve-css 0.1.2, where the ink was muted, the border was faint and a `figcaption`
  sat out of line with the text it credits.
- **The vendored carve-css layers match the published 0.1.4 release** (#225, #228, #235), and a test compares their bytes offline so a hand-edit or a later drift fails the build. Two effects were reachable in the preview before: a gallery tile cropped an image nested inside the tile to the tile's aspect ratio, and seven public control tokens were missing, so the gallery grid could not be retuned. `contrast.css` and `extensions.css` are vendored now as well, which remaps both halves of the accent pair under forced colors where a code-callout badge previously sat near 1.50:1.
- **The bundled sample file's cross-reference resolves again** (#232). Its target differed from the heading id only in case, which the current engine no longer matches, so the reference rendered as literal text.

## [0.1.10] - 2026-10-01

### Added

- **Import Markdown or HTML as Carve** (#205). Two actions in the Project view context menu and the Tools menu convert a `.md` or `.html` file through the bundled engine, write a sibling `.crv`, ask before overwriting and open the result.
- **Fenced code bodies highlight in the fence's language** (#207, #210). 38 languages plus `carve` for Carve inside Carve, using the IDE's own TextMate bundles. A language the IDE ships no bundle for keeps a flat body.
- **Fences tagged `carve` highlight in the preview** (#206). The preview vendors the highlight.js Carve grammar from carve-grammars beside its licence.
- **The HTML export highlights code, `{.diff}` fences and Carve fences** (#207, #208). The exported page inlines highlight.js, the Carve grammar and the theme, so it works wherever it is copied, and runs the same diff presentation as the live preview.
- **Table markup is colored** in the offline preview and in the HTML export, from the shared carve-grammars palette (#209).

### Changed

- The renderer and language server bundle carve-js 0.1.9 (#214).
- **The language server's export source actions are turned off** (#205, markup-carve/carve-lsp#262). The plugin has its own export actions, and the option is re-sent on a configuration change so the server's defaults cannot come back.

### Fixed

- Headings and captions retain inline highlighting, including emphasis, code, math, footnotes, comments, and span attributes. Unclosed inline regions stop at the heading or caption line (#217, #219, #222).
- Headings are recognized after nested and indented quote prefixes (#220).
- Code spans match full backtick runs, and empty inline comments are recognized in paragraphs and headings (#219).

## [0.1.9] - 2026-09-21

### Added

- **Includes expand in the preview** (#197). A `{{ path }}` directive renders the included document, through the engine's expansion pass. Configure the containment root under Settings > Tools > Carve > Includes.
- **Export and copy the flattened document** (#198). Two actions write the assembled document out as one self-contained `.crv` file or put it on the clipboard. Both report the renamed ids and the targets they could not read.

### Changed

- **The vendored engine and language server are the current releases** (#150, #196, #200). The preview bundle and the server run carve-js 0.1.7, and the server is carve-lsp 0.1.7.

### Fixed

- **Highlights stay visible in dark themes** (#188, #189). `=...=` and `{=...=}` use a high-contrast pale-yellow mark with dark bold text in both the editor and preview instead of muted diff and warning colors.
- **A refused include is named in the export report** (#200). A target outside the include root was left out of the list of files the export could not read.
- **Editorial spans close at their first closer** (#195). `{+a {-b+}` inserts `a {-b`, where a braced opener used to swallow the closer.
- **Highlighting of emphasis, code spans and braced spans matches the spec** (#170, #173, #180, #182, #186, #187, #194). Bare runs carry inline content, a code span is opaque to a bare delimiter, and a bold run opens and closes where the spec reads it.
- **Highlighting of link destinations, attribute blocks, comments and substitutions matches the spec** (#154, #156, #159, #162, #163, #171, #183, #193). A bare delimiter inside a destination no longer closes a run, a detached attribute block is prose, a trailing comment in a heading or caption is scoped, a comment may hold a `}`, and a substitution splits only at a top-level arrow.

## [0.1.8] - 2026-09-15

### Added

- **Includes resolve in the editor** (#130). The bundled language server gives go-to-definition from a `{{ path }}` directive, path completion, the included file's headings in the Structure view, and a warning on a target that does not resolve. Configure it under Settings > Tools > Carve > Includes.
- **Export Bundle** (#140). The editor context menu writes a document and every file it includes into a `<name>.bundle` folder beside it.
- **`diff` fences in the preview** (#143). Added and removed lines are marked and colored.

### Fixed

- **The preview loads on PhpStorm 2026.2** (#144). JCEF moved behind its own plugin class loader there, and opening the preview threw `NoClassDefFoundError`.
- **An include directive highlights as one construct** (#125, #132, #137). A quoted option value stays one value, and a `}}` inside quotes no longer ends the directive.
- **A code fence at a list item's body column highlights as a fenced block** (#139), not as inline code.

## [0.1.7] - 2026-09-09

### Fixed

- **The shipped sample file is valid Carve** (#112). Two constructs in the bundled example did not do what the surrounding prose said, and the plugin's own inspection flagged both: a heading carried a trailing `{...}` block that Carve renders as literal text, and a `:::details` fence with no space after the marker opened no container. Both are corrected and the inspection reads clean.
- **An escaped `=` does not close a highlight** (#117). The engine renders `x =\= y` as `x == y` with no mark, but the highlight rule closed on the escaped `=` and colored a run the engine does not. The rule now consumes the escape as a pair, matching the engine.

## [0.1.6] - 2026-08-27

### Added

- **The preview works offline and makes no outbound request** (#111). The preview page pulled six files from `cdn.jsdelivr.net` at render time - highlight.js and its two themes, Chart.js, MathJax and Mermaid - so with no network it silently lost code colours, charts, math and diagrams, and with a network every opened `.crv` file announced itself to a third party from inside the IDE. All six now ship in the plugin (5.2 MB; highlight.js 11.9.0 BSD-3-Clause, Chart.js 4.5.1 MIT, MathJax 3.2.2 Apache-2.0, Mermaid 11.17.2 MIT, each with its licence text) and are referenced from disk. Versions are the ones the CDN specifiers resolved to, pinned rather than upgraded.
- **A copy button on every code block** (#111). A 14px icon beside the language name, visible without hovering and solid under the pointer. It copies through the IDE rather than the browser clipboard, so the text lands where the rest of the IDE reads it and no clipboard permission is in the path; the button turns green or red for a moment so a copy that fails is never silent.
- **Export to Markdown** (#109). The bundle has exported `carveToMarkdown` all along; the export menu reached only `carveToHtml`, so the engine's other targets were unreachable from the IDE. What lands on disk is the engine's Markdown, with no wrapper - unlike the HTML export, which builds a standalone page around its output.
- **The listing states what the plugin does** (#109). Inline validation that needs no Node.js, the syntax colour page and the Carve settings page were all registered and none were mentioned, and the preview line now says it styles the container recipes. It also states the 2025.1 floor, so a 2024.3 user reads it before installing rather than after.
- **The preview styles the container recipes out of the box** (#105). Admonitions, sidebars and the rest of the container family render with the shared Carve tokens instead of unstyled default markup.

### Fixed

- **The preview registers on a module that exists** (#104). The split editor and the tool window were registered behind `<depends optional="true">com.intellij.modules.jcef</depends>`, and no IDE declares that module - JCEF is platform code in `lib/app-client.jar`, not a plugin - so neither extension point was ever registered anywhere and `Toggle Carve Preview` looked up a tool window that did not exist and returned silently. Both register unconditionally now and ask `JBCefApp.isSupported()` directly, so a runtime without a browser opens `.crv` in the plain editor and offers no dead control.
- **A bare boolean attribute does not start with an underscore** (#90, #87). `{_x}` scoped as an attribute block where the engine renders it as text, and `{_x_}` collided with a forced underline; `{_k=1}`, `{#_id}` and `{._c}` keep their leading underscore. All seven sites spelling the item alternation take the narrowing, `CarveMarkerScanner` included.
- **A table cell's marker run ends at a space** (#91, #86). The header rule was a bare `|=`, so it took the marker wherever the two characters stood and `|=hot= is the reading |` came back a header cell holding `hot=`. The alignment run is scoped for the first time, and only where the engine reads one.
- **A hyphen run before a word is a flag, and an empty brace pair is text** (#92, #85). `git log --oneline` colored as an en dash; the doubled arrows are scoped and `=>` is no longer one; `{//}` through `{##}` render literally, while `{--}` is the braced en dash rather than a deletion.
- **The preview pane and the language server run the same engine** (#94, #93). The plugin ships carve-js twice and the two copies were 42 commits apart, so the two halves of one editor could disagree about one document. Both bundles are built from one revision by one script that takes it as an input, and `CarveBundleProvenanceTest` compares the two headers instead of reading one file at a time, so they cannot drift apart again.
- **A colon fence's marker separator is a run of spaces** (#102). Every slot in the opener used `\s*`, so `:::note`, `:::<TAB>note`, `:::|`, `:::<TAB>[l]` and `::: note<TAB>"T"` all colored as containers where the engines read an ordinary paragraph, and so did `::: {.sidebar}`, where an attribute block cannot ride the opener at all. A tab belongs at the start of a line and nowhere else on one. The bare label keeps its glued form - `:::[l]` does open a div, measured - and the rule is anchored to its own line now, so a container scope no longer runs past the end of it.
- **A caption marker followed by only whitespace is not a caption** (#99). The rule was ` +(.+)$`, so the separator could give a space back to let the content group match, and a marker with nothing after it colored as a caption. The headings rule has carried that guard all along and both sibling ports already had it; this grammar had drifted alone.
- **Block quotes retain the scopes of the constructs inside them** (#98). Headings, thematic breaks, tables, captions, code fences and inline constructs behind a quote marker are now tokenized as their own constructs inside the quote instead of flattening to quote text.
- **All construct-ledger payload leaks and attribution gaps are closed** (#97). Fenced and inline code plus both braced comment families keep their payload inert across the generated sweep; reference images, footnote definitions and symbols carry their own identities; and the shared ledger now records the grammar's intentional grouped rules.

### Changed

- **The preview is styled from the Carve design tokens** (#111). `tokens.css` was injected into the page and referenced zero times, while the page hardcoded a second palette (`#2c3e50`, `#3498db`, `#f4f4f4`, `#bdc3c7`) and restated all of it again in a parallel `body.dark` block. Two palettes in one document was the defect. Every colour now resolves through a `--carve-*` token and dark mode comes from `data-theme` on the root element - which an IDE theme switch now moves, so the whole page follows the theme instead of only the code colours doing so. Chart.js labels and grid lines take the same ink, so a chart is legible on a dark theme.
- **A code block is one flat surface** (#111). The heavy frame around code fences was not a border: the page painted the `<pre>`, and the highlight.js theme painted `pre code.hljs` a different shade with 1em of its own padding on top of it, leaving an inset rectangle. The theme now loads before the page's own rules and one rule zeroes that padding and background. Heading underlines are gone except a hairline under `h1`, and the language badge and header bar lost their boxes.
- **A heading's permalink appears on hover** (#111). The `headingPermalinks` extension puts an `<a class="permalink">` pilcrow after every heading and nothing styled it, so a document that is mostly headings ended every one of them in a coloured paragraph mark. It fades in when the heading is under the pointer or the link takes focus.
- **The preview, HTML export and language server run on a released engine, against a released spec** (#99). Both engine bundles are rebuilt from carve-js `37ed8904` - the published 0.1.5 - and the spec pin moves to carve `375e1f37`, the published 0.1.4. The two now agree exactly: 0 of 1538 corpus documents render differently, where the engine this release started from missed 87 of them. That pass moved only the engine inside the language server; the server itself follows below.
- **The published vendor address is the project's noreply one** (#95). JetBrains renders the vendor email on the public plugin page, so it is published metadata rather than repository bookkeeping, and it carried a personal address. The marketplace only refreshes on a new version, so the change becomes visible with this release.
- **The minimum IDE is 2025.1** (#106). The plugin required 2024.3 and built on a toolchain that warned on every run it could not build for 2024.2 and later; it now builds on the IntelliJ Platform Gradle Plugin 2.x against 2025.1, so `since-build` is `251`. Anyone still on a 2023 or 2024 IDE keeps 0.1.5 and stops receiving updates. There is still no `until-build`: the plugin claims every train from 2025.1 onward, and the Plugin Verifier runs against 2025.1, 2025.2 and 2025.3 to back that claim.
- **The bundled language server is a released one** (#110). The plugin shipped a server built from carve-lsp `ef1ca246` - twelve commits past `v0.1.3`, thirty-eight short of main, a revision no carve-lsp user could install. It is rebuilt from the published `v0.1.4` (`305ebbd8`), still linked against carve-js `37ed8904`, the published 0.1.5, so the two vendored engines stay one revision. `lsp/server.js` and `lsp/VERSION` name the release beside each commit now: a sha alone never said whether a pin was a release, which is how an unreleased server shipped in the first place, and `CarveBundleProvenanceTest` rejects a bundle built from an untagged commit.

## [0.1.5] - 2026-08-21

### Added

- **The delimited inline comment `{% ... %}` is highlighted** (#84, markup-carve/carve#1239). It had no rule at all, so the payload read as ordinary text and the markers inside it stayed live. Scoped whole, in paragraphs and in table cells.
- **A bare `::: figure` is a composite figure, not a generic container** (#68, markup-carve/carve#1215). `::: figure "A title"`, `::: figure [g]` and `:::<TAB>figure` are other productions and keep every scope they had. Groups do not nest. The caption after the closing fence stays an over-approximation shared with every Carve TextMate grammar - it sits one line past the closer, outside any begin/end span.
- **The language attribute `{:fr}` is scoped** (#67, markup-carve/carve#1114). An unrecognized attribute item does not degrade gracefully: one bad item left the whole block unscoped, so a span carrying a language lost its attribute coloring entirely. All six sites that spell the item alternation take it, including both glued marker rules.

### Fixed

- **A block opener on a list item's marker line opens the block there.** Seven shapes took no scope, or the wrong one: `- > q` (#75), `- %%%` (#76), `- # h`, `- ---`, `- ::: d`, `- :: term` (#79), and `` - ```js `` with `- |= a |` (#83). The comment fence was the damaging one - it opened no block, left the hidden body live, and ran to the end of the document, graying out every block after the item. All seven now share one marker prefix, so the family accepts and rejects the same marker forms, and each leaves the marker its own list scopes.
- **Opening a `.crv` file no longer fails when JCEF is not on the plugin's class path** (#88). JCEF is its own plugin - `com.intellij.modules.jcef` - rather than part of `com.intellij.modules.platform`, and this plugin declared no dependency on it, so `JBCefBrowser` was missing and `CarvePreviewEditorProvider` threw `NoClassDefFoundError` on PhpStorm 2026.2. The provider hides the default editor, so the file did not open at all. The two preview extension points moved into an optional `carve-jcef.xml` that loads only where JCEF does: without it the text editor opens the file and highlighting, export, templates and the language server are unaffected.
- **The preview, HTML export and language server run on a current engine again** (#70, #72). The vendored bundle rendered 23 of 1317 corpus documents differently where a bundle built from carve-js `main` renders them correctly. Rebuilt from carve-js `5695480e` and carve-lsp `ef1ca246`, with the spec pin moved to carve `b78950f` - the revision carve-js itself pins, so the engine and the corpus agree rather than the engine running ahead of the goldens: 0 of 1330 documents render differently now.
- **An unclosed fence is pinned per fence** (#82). `%%%` degrades to a line comment and hides nothing, while ` ``` `, `~~~` and `:::` run to the end of the document - so bounding the code fence by analogy would be the regression. The comment fence's own case is not fixable in a TextMate grammar: whether the opener is a fence depends on whether a closer appears later, and a begin pattern sees one line.

### Changed

- **The spec corpus is a declared test input** (#71). The shared-corpus tests reach `spec/tests/corpus` by file path, so moving the submodule changed nothing Gradle tracked: a 108-document pin bump left `./gradlew test` `UP-TO-DATE` in 9 seconds having run no test, while `--rerun-tasks` on the same tree failed twice. CI never saw it - a fresh checkout has no build cache - so the one place it bit was a human reviewing a bump locally.
- **The spec pin is current** (#70, #72, #78): 1131 -> 1330 corpus documents. Twenty-five new categories are classified, all SKIP - block context a line-based grammar cannot see, or render-time behavior with no token. Four of them record a MEASURED FALSE POSITIVE instead of a reason to skip, so a golden would pin the wrong answer: empty brace pairs, `{--}` and flag-shaped hyphen runs (#85), the table header marker claiming plain cells (#86), and a boolean attribute starting with an underscore (#87). Two goldens changed, both following upstream edits to the corpus input rather than a grammar regression. Two population guards that could not fail are replaced - the bundle corpus test asserted `>= 500` against 1131, and the corpus script rejected only an entirely absent corpus - and `spec-drift.yml` now gates the pin's AGE at ten days, since distance would be red every morning.

## [0.1.4] - 2026-08-11

### Changed

- **The preview and HTML export render on a current engine again** (#62). The vendored `carve.iife.js` was 363 commits behind and rendered 140 of 690 corpus documents differently - none of them threw, so the preview showed wrong HTML with nothing to indicate it. Rebuilt from carve-js `3d95e948`: 0 of 690. The language server moved to carve-lsp `14320242`, taking its engine to the published 0.1.2 (91 of 690); carve-lsp pins the published package, so the rest needs a carve-js release (markup-carve/carve#608). Two documents still differ, both recorded: one whose golden changed upstream after the spec pin, and one with 100 nested containers that overflows the GraalJS host stack.
- **A bullet glued to an attribute block is a marker, and both marker rules validate the payload** (markup-carve/carve-grammars#126). `-{#x} item` and `-{title="a}b"} item` went uncolored on lines that ARE list items, and three goldens pinned it. The guard requires valid attribute syntax rather than any brace, so `-{+a+} text` stays the paragraph it renders as; identifiers are strict (PART 9 §14). Known limitation: the checkbox after a glued block is not scoped.
- **A mixed-case roman run is not an ordered marker** (markup-carve/carve-grammars#118). One class matched any mixture of cases, so `Vim.`, `Mix.` and `Ix.` colored as lists - the shape of a word starting a sentence. Not a length rule: `mix.`, `ivx.` and `IVX.` do open lists, so the fix is two classes.
- **The annotator highlights a marker glued to an attribute block, the bare dot, and roman runs** (#55). `CarveMarkerScanner` demanded a space straight after the marker and carried neither the bare dot (markup-carve/carve#472) nor roman runs, so the two highlighting paths disagreed on `1.{#x} item`, `. first` and `iv. fourth`.
- **An ordered marker glued to an attribute block needs content after it** (markup-carve/carve-grammars#85). `1.{#x}` renders as a paragraph and `1.{#x} item` as a list item; the old guard was satisfied by any brace, so MARKER REQUIRES CONTENT never reached past the block.
- **A run of spaces is not heading content** (#47). `#` followed by two spaces scoped as a heading, where the engine renders `<p>#</p>`. Found by a shared block battery, now vendored here.
- **A marker alone on its line is prose** (#44, markup-carve/carve#513). The rule was written `\s+` and `\s` matches the line's own newline, so `-`, `1.`, `::` and their spaced forms all scoped as markers.
- **A blockquote marker takes a space** (#42, markup-carve/carve#525). `>no space`, `>>x` and `>\tx` render as paragraphs, and `>>` is not a nested marker. Both the grammar and `CarveMarkerScanner` carried the old rule.
- **The spec submodule is current again** (#38): 392 -> 529 corpus documents. Fifty-five new categories classified, `symbols` and `inline-literal` COVERED and the other 47 SKIP with a reason. Three entries were upstream renames rather than removals.

### Added

- **Syntax highlighting for the inline literal.** A `!` before a verbatim backtick span (`` !`/kaet/` ``) renders its content as prose, so notation that collides with the bare emphasis delimiters needs no per-character escaping. A trailing `{...}` stays a separate attribute block.

### Fixed

- **An orphaned golden can no longer rot unnoticed.** The snapshot test only fails on goldens it looks for, so a renamed category left its `.tokens` file with nothing reading it - three had accumulated. The coverage-matrix test now fails on any golden with no corpus file behind it.
- **Inline footnote content is parsed as inline markup.** `^[...]` was a flat match, so nested emphasis and code did not highlight and `^[a \] b]` terminated the note early. It is a line-bounded `begin`/`end` now, so an unclosed `^[` still cannot leak.
- **An escaped `\^[` is no longer a footnote**, including in a table cell, where the top-level escape rule is not in scope.
- **Table cells highlight footnotes, citations, mentions, tags and symbols**, all of which the row pattern list omitted.
- **A div fence opening on a list marker is highlighted again.** `- ::: note` is corpus-pinned but the rule was anchored past the bullet, so the whole opener fell through to plain text.
- **A definition-list term no longer swallows the rest of its line.** Only the marker is scoped, mirroring the single-colon rule.
- **An unquoted attribute value containing dots keeps its value scope.** In `{k=v.w}` the `.w` scoped as a class; unquoted values are consumed whole, which also fixes `{lang=en-US}`.
- **Unclosed inline literal and math openers no longer leak.** Both were open-ended begin/end pairs, so an unclosed `` !` `` or `$` highlighted every following paragraph. Both are closed-span match rules now, like inline code.
- Table alignment colons in a GFM delimiter row get their own scope, and table cells highlight raw inline, inline literals and math.
- **`checkGrammarDrift` reports far less noise.** It compared prose comments and normalized only one scope-name convention; divergent shared rules dropped from 13 to 7, and the 7 are real. It also stopped reporting two phantom missing features, where upstream splits into rules this grammar folds together - each declared delta must be backed by a fixture, so the declaration cannot hide a genuine gap.
- **The `downloadGrammar` task no longer destroys the committed grammar.** It streamed vscode-carve's grammar straight over the committed copy, rewriting 111 scope names, deleting the three plugin-only rules and clobbering 13 of the 28 shared ones. It is a read-only `checkGrammarDrift` now, failing only on the actionable category.

## [0.1.3] - 2026-07-14

### Added

- **Distinct, customizable colours for structural markers, with a Color Scheme page.** TextMate
  gave every marker (`#`, `-`, `+`, `:::`, `|`, `>`, code fences) the same keyword colour. A new
  annotator now colours each one differently - each default drawn from a semantic scheme colour so
  it matches the active theme (a fence marker takes the code/string colour, and so on) - and every
  colour is editable in Settings | Editor | Color Scheme | Carve. Code, strings, comments, emphasis
  and links are left to TextMate, so files still look familiar.

### Added

- **The preview scrolls in step with the editor.** carve-js stamps each top-level block with
  `data-source-line`, and the preview jumps to the nearest preceding anchor as the editor's
  visible area moves. One-way (editor to preview) - syncing back would need a browser scroll
  listener and risks a feedback loop. Anchors are preview-only, so HTML export stays clean;
  with the carve-php renderer (which cannot emit them) the preview simply does not scroll.

### Fixed

- **Structural markers are highlighted instead of looking like literal text.** The `+` list
  continuation, `::` / `:` definition lists, `:::` divs, list bullets, table pipes, fences and
  every other delimiter were tokenized correctly but scoped under `markup.list.*` and
  `punctuation.definition.*` - roots that IntelliJ's TextMate engine does not map to any
  color, so they rendered as plain text. Re-scoped the markers onto roots IntelliJ actually
  maps (`keyword.operator.*`, `entity.name.*`, `variable.parameter.*`), which takes the
  grammar from 38 colored scopes to 103. A new test pins the rule so a new scope cannot
  silently become invisible again.

- **Live preview no longer fails to render on current IDE builds.** The bundled GraalJS
  (`org.graalvm.js:js:23.0.2`) shipped a Truffle runtime that calls
  `sun.misc.Unsafe.ensureClassInitialized`, a JDK-internal method removed in recent JDKs.
  On a current JBR this threw `NoSuchMethodError` while building the polyglot context, so
  opening a `.crv` file produced no preview. Moved to the modern polyglot coordinates
  (`org.graalvm.polyglot:polyglot` + `js-community` 24.2.1).
- **Marketplace "What's new" no longer drifts from the release.** `<change-notes>` is now
  generated from `CHANGELOG.md` at build time instead of being hand-maintained in
  `plugin.xml` - 0.1.2 shipped carrying 0.1.1's notes because the block was never updated.

### Changed

- **Superscript and subscript are braced-only (`{^sup^}` / `{,sub,}`); bare
  `^sup^` and `,sub,` no longer exist** (upstream spec change, markup-carve/carve#259).
  A bare `^` or `,` is literal text, so the bare emphasis delimiter set is now
  `/ * _ ~ =`. The TextMate grammar no longer highlights the bare forms, and the
  `csup` / `csub` live templates now insert the braced forms. Line-start `^ `
  captions, table header rowspan `^` cells and `^[...]` inline footnotes are
  unaffected.
- **LSP4IJ is now an optional dependency.** The plugin loads with only syntax
  highlighting, live preview, HTML export and live templates when LSP4IJ is not
  installed; the language-server features (diagnostics, completion, outline,
  hover, code actions, rename, formatting, semantic tokens) activate when the
  [LSP4IJ](https://plugins.jetbrains.com/plugin/23257-lsp4ij) plugin is present.
  Previously LSP4IJ was a hard dependency, so the IDE refused to load the plugin
  until it was installed. The LSP4IJ extension points moved to an optional
  `carve-lsp.xml` config file.

## [0.1.2] - 2026-07-12

### Changed

- **The `.carve` file extension is no longer registered; `.crv` is the only
  Carve extension.** Rename any `.carve` files to `.crv`.

### Added

- Syntax highlighting for citations (`[@key]` groups: keys, integral `+`,
  per-item modifiers, separators) and code callouts (`<N>` markers on
  annotation lines and at end of line), with a hand-authored fixture snapshot
  test class alongside the corpus goldens

### Fixed

- TextMate grammar: `#critic-markup` and `#emphasis` now run before `#attributes`,
  which was consuming `{+ins+}` / `{-del-}` / `{~old~>new~}` / `{#comment#}` and
  every brace-emphasis form
- TextMate grammar: brace forms `{=highlight=}`, `{,sub,}`, `{^sup^}` tokenize
- TextMate grammar: cross-references (`</#id>`) get their own link scope instead
  of leaking into the `#tag` rule; inline footnotes (`^[...]`), hard breaks
  (trailing backslash) and `:: term` definition lines tokenize
- TextMate grammar: extended task states `[-] [_] [>] [?]`; a lone `+`
  list-attach marker is no longer stolen by the table-continuation rule
- TextMate grammar: word-boundary guards on bare `*bold*`, `~strike~`, `^sup^`
  so intraword delimiters stay literal per spec (fixture corpus asserted the
  old bold behavior as a golden - the corpus text itself says "stay literal")
- Vendored JS bundles no longer leak machine-local build paths in module
  comments; both bundles rebuilt from their pinned source commits

## [0.1.1]

### Added

- LSP support via LSP4IJ, backed by the bundled carve-lsp server: diagnostics,
  completion, code folding, structure/outline and breadcrumbs, hover, quick
  fixes/intentions (Djot/Markdown to Carve migrations), rename, formatting,
  semantic highlighting, and code lenses. Requires Node.js on the PATH (or set
  in Settings | Tools | Carve).
- Preview rendering for the extension set: code groups/tabs, inline and block
  spoilers, Mermaid diagrams, and Chart.js charts.
- Code-block language badges and filename header bars in the preview.

### Changed

- Refreshed the bundled carve-js renderer (list tables, math blocks,
  details/disclosure, and the latest core fixes).
- Highlighting updated for the latest syntax: block headers (`"..."`) and
  grouping labels (`[...]`) on code fences and `:::` divs, and GFM `|---|`
  delimiter rows.
- Preview re-renders all extensions live as you type (single hydration pass on
  load and after every edit).
- Minimum supported IDE raised to 2024.3 (build 243). 2024.1 and 2024.2 are no
  longer supported.

### Fixed

- The `chl` and `csub` live templates inserted doubled delimiters (`==`/`,,`);
  corrected to the canonical single `=`/`,`.
- The preview no longer raises a read-access threading error when editing or
  pasting.
- Modernized deprecated platform API usage (file-chooser fields, JBCef browser,
  action update thread).

## [0.1.0]

Initial release.

### Added

- Syntax highlighting via the shared TextMate grammar (lockstep with vscode-carve).
- Live preview panel in a split editor view, updating as you type.
- IDE theme sync - the preview follows the IDE dark/light mode.
- Code highlighting in preview code blocks (highlight.js).
- Export to HTML from the editor context menu.
- Live templates for Carve's visual mnemonics (type `c` + `Tab`).
- File type recognition for `.crv` and `.carve`.
- Two preview renderers: bundled carve-js (GraalJS, no dependencies) and
  carve-php (PHP CLI via markup-carve/carve-php).
- Custom preview CSS, layered from file-, project-, and settings-level sources.

[Unreleased]: https://github.com/markup-carve/intellij-carve/compare/0.1.17...HEAD
[0.1.17]: https://github.com/markup-carve/intellij-carve/compare/0.1.16...0.1.17
[0.1.16]: https://github.com/markup-carve/intellij-carve/compare/0.1.15...0.1.16
[0.1.15]: https://github.com/markup-carve/intellij-carve/compare/0.1.14...0.1.15
[0.1.14]: https://github.com/markup-carve/intellij-carve/compare/0.1.13...0.1.14
[0.1.13]: https://github.com/markup-carve/intellij-carve/compare/0.1.12...0.1.13
[0.1.12]: https://github.com/markup-carve/intellij-carve/compare/0.1.11...0.1.12
[0.1.11]: https://github.com/markup-carve/intellij-carve/compare/0.1.10...0.1.11
[0.1.10]: https://github.com/markup-carve/intellij-carve/compare/0.1.9...0.1.10
[0.1.9]: https://github.com/markup-carve/intellij-carve/compare/0.1.8...0.1.9
[0.1.8]: https://github.com/markup-carve/intellij-carve/compare/0.1.7...0.1.8
[0.1.7]: https://github.com/markup-carve/intellij-carve/compare/0.1.6...0.1.7
[0.1.6]: https://github.com/markup-carve/intellij-carve/compare/0.1.5...0.1.6
[0.1.5]: https://github.com/markup-carve/intellij-carve/compare/0.1.4...0.1.5
[0.1.4]: https://github.com/markup-carve/intellij-carve/compare/0.1.3...0.1.4
[0.1.3]: https://github.com/markup-carve/intellij-carve/compare/0.1.2...0.1.3
[0.1.2]: https://github.com/markup-carve/intellij-carve/compare/0.1.1...0.1.2
[0.1.1]: https://github.com/markup-carve/intellij-carve/compare/0.1.0...0.1.1
[0.1.0]: https://github.com/markup-carve/intellij-carve/releases/tag/0.1.0
