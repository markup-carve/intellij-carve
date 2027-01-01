# Report: points for the next patch release

Base: `origin/main` at 70d761b. Branch: `cloud/b14-intellij`. The spec is at tag 0.2.4, the bundled engine is carve-js 0.2.5.

## What changed

| Point | Result |
|---|---|
| 1 Preview order | Fixed. Each render takes a number and an older one is dropped. An update before the page has loaded leads to one render at the end of the load. The new logic is in `CarvePreviewUpdates`. |
| 2 Grammar drift | Fixed. The reference is v0.2.5, the check says `ACTIONABLE: 0` and `STALE DECLARATIONS: 0`, also against vscode-carve main. |
| 3 CSS drift | Did not reproduce, nothing changed. |
| 4 Spec submodule | Did not reproduce, nothing changed. |
| 5 Paste | Fixed. HTML with a table is read as cells only with the mark of a spreadsheet or an image flavor. A spreadsheet copy gets its header row without an image and with an empty first column. |
| 6 Editor colors | Fixed in four commits: tab behind a colon, comment closers, heading below a line that is no block, attribute values in italics and bold. |
| 7 Chart fence | Fixed. The preview shows the source, as the export does. |
| 8 Engine comment | Worded without a version. No test, it is a comment. |

### Point 2 in detail

The check named eight rules, the seven of the task and `term-behind-a-marker`. Each has a fixture that `CarveGrammarDeclarationTest` measures.

- Covered by a local rule: `headings-attached-to-an-item`, `include-directive-behind-a-marker`, `table-cell-text`, `term-behind-a-marker`.
- The engine of the IDE cannot run them, and a local rule colors the same text: `description-list-in-quoted-item` and `glued-attributes` (both look back over a variable length), `task-state` (included from captures only).
- Two showed real gaps, so the grammar was fixed: `markers-behind-a-marker` is ported (`: - item`, `[^a]: 1. item` and `- 1. item` had no color on the inner marker), and attributes behind bold, italics, code and links in a heading are now colored (only those behind a span were).

Two token snapshots changed for this: `syntax-blocks-246` (`. [x] . x`) and `syntax-blocks-258` (`[^1]: - a`). C2-B-058 and C2-B-229 decide it: the inner marker is a marker.

### Changed expectation

`CarveMarkerLineCommentFenceTest` expected that a wider run inside a quoted comment does not close it. C2-B-109 says that a run at least as long as the opener closes. The case now uses a shorter run, which does not close, and a new test covers the longer ones.

## Points of the task that did not match

- 2: the reference points to `vscode-carve`, not `tree-sitter-carve`. tree-sitter-carve has no v0.2.5.
- 3: the newest published carve-css is 0.2.3, which is what is vendored. Output of the check: `all four vendored layers match carve-css main 515e579c6d59d131a0bb470491ffa5a47d52fa25`, exit code 0.
- 4: the submodule is at b95d5dd1d, which is tag 0.2.4, the newest tag. The tests that read it pass.
- 6, comments: the task reads as if `%%% note` should close and a longer bare run should not. The editor did this, or close to it, and the engine does the opposite: C2-B-109 and C2-B-110 let only a bare run of at least the length of the opener close. This holds everywhere, not only in definitions.
- 6, `/see [text]{title="a/b"} now/`: the italics did not end early, they were missing altogether.
- The commit message for the attribute values names C2-I-028, which defines the block. The clause that decides it is C2-I-035; the comments in the code name that one.

## Repro

The new tests on the code of `origin/main`, in a copy of the repository:

```
./gradlew test --tests '*TransferContentTest' --tests '*CarveMarkerScannerTest' --tests '*CarveVisibleColorTest' \
  --tests '*CarvePreviewHtmlTest' --tests '*CarveUpstreamBlockPortTest' --tests '*CarveMarkerLineCommentFenceTest'

FAIL CarveMarkerLineCommentFenceTest aLongerRunClosesTheFence: 2 of 14 shapes failed
FAIL CarveVisibleColorTest testEveryMarkerOfAConstructIsColored: %%% / x / %%%% / y: plain is ``, not `y`
FAIL CarveVisibleColorTest testADelimiterInAnAttributeValueEndsNoRun: expected [/see [text]{title="a/b"} now/] but was []
FAIL TransferContentTest aTableCopiedFromAWebPageKeepsItsFormatting: | *1* | [x](https://example.com/) | became | 1 | x |
FAIL TransferContentTest aSpreadsheetCopyGetsAHeaderRowWithoutAnImage
FAIL CarvePreviewHtmlTest a chart that cannot be drawn shows its source
FAIL CarveMarkerScannerTest onlyABareRunThatIsLongEnoughClosesAComment
FAIL CarveMarkerScannerTest aTabBehindADefinitionMarkerMakesText
FAIL CarveMarkerScannerTest aHeadingBelowALineThatIsNoBlockIsText: ::a[x] and [y] / # H
FAIL CarveMarkerScannerTest aHeadingBelowASnippetDefinitionWithAnIdIsText: {$v #x}: 1 / # H
FAIL CarveUpstreamBlockPortTest aBlockGluedToAnInlineInAHeadingIsAttributes
FAIL CarveUpstreamBlockPortTest aMarkerBehindAnotherMarkerIsAMarker
```

All of them pass on this branch. The tests of `CarvePreviewUpdates` cannot compile on the base, because the class is new. They cover the order logic and that the panel uses it; the panel was not run in a real IDE window.

## Checks

| Check | Result |
|---|---|
| Whole test suite | 1454 tests, 0 failed, 4 skipped (2 `CarveSubstitutionShapeTest`, 2 `CarvePhpConverterTest`; skipped on the base too) |
| `checkGrammarDrift`, `checkGrammarDeclarations` with v0.2.5 and with main | pass |
| `checkGrammarConstructs` with main | pass |
| `buildPlugin`, `verifyPluginStructure` | pass |
| `graalSmoke -PgraalSmokeJdk=21` | pass |
| `carve-bundle-conformance.test.mjs`, `check-carve-css-drift.test.mjs` | 11 and 2 pass |
| `check-carve-css-drift.sh`, `check-fence-languages-drift.sh`, `check-lsp-bundle.sh` | pass |
| `generate-fence-languages.mjs --check`, `generate-line-inline.mjs --check` | pass |
| `preview-offline-probe.mjs` | pass, 15 checks in Chromium without a network |

The Gradle checks ran in a copy of the repository with a patched build file, because the download hosts of JetBrains are blocked here. It uses IntelliJ Community 2025.1 and its TextMate plugin from the official `jetbrains/qodana-*` images, LSP4IJ 0.30.3 from its GitHub release, the bundled test framework, and no code instrumentation. The build file of the branch itself was not run unchanged.

The full suite ran on the end state and after the four commits of point 6, not after every single commit.

Not run: `verifyPlugin` (needs downloads from JetBrains), the other versions of the `graalSmoke` matrix, the nightly workflows.

## Time

Best of several runs in ms, before and after. Inputs are 128 KB, the two with one long line 20 KB.

| Input | Scanner | Grammar |
|---|---|---|
| Ordinary document | 11.6 / 11.9 | 74 / 71 |
| `::a[x] and [y]` | 108 / 74 | 141 / 96 |
| `{{ a.crv}}` | 81 / 81 | 319 / 354 |
| `{$v #x}: 1` | 77 / 79 | 160 / 149 |
| Comment blocks | 32 / 25 | 133 / 86 |
| `%%% a` that never closes | 54 / 97 | 102 / 98 |
| `:` and a tab | 195 / 138 | 313 / 315 |
| Attribute value in italics | 12.5 / 12.3 | 103 / 66 |
| The same on one long line | 0.04 / 0.04 | 479 / 217 |
| The same, italics never close | 0.04 / 0.04 | 505 / 479 |
| `: - x` | 178 / 169 | 302 / 420 |
| `# T *b*{.a}` | 53 / 51 | 432 / 569 |

Three inputs are slower because more of them is read now. Every second `%%% a` used to close the one above, so half of the text was skipped. The markers in `: - x` and the attributes in headings had no color before.

| Paste, 128 KB | Before | After |
|---|---|---|
| Web table | 0.3 | 14 (converted as HTML now) |
| Prose | 0.4 | 0.5 |
| Google Sheets | 0.3 | 1.5 |
| Only `<` signs | 0.3 | 4.5 |

## Spec repository before and after

1322 `.crv` and `.md` files. The engine bundles are not touched, so HTML and formatted source are the same and were not rendered again. Compared were the colors of the scanner and of the grammar.

- Scanner: no difference.
- Grammar: 67 files differ. Under `tests/upgrade-replay/examples/edge-cases` unless named:
  - Inner marker of a marker line colored, and the code fence behind it opened and closed (C2-B-058): `docs/upgrade-0-2/descriptions.md`, `docs/upgrade-0-2/footnotes.md`, `spec/0.2/syntax-blocks.md` and 0410, 0447, 0455, 0547, 0553, 0616, 0618, 0626, 0630, 0632, 0643, 0645, 0653, 0683, 0686, 0688, 0697, 0700, 0744, 0750, 0752, 0753, 0757, 0760, 0796, 0800, 0807, 0811, 0838, 0853, 0855, 0855, 0856, 0856, 0863, 0864, 0864, 0864, 0868, 0868, 0873, 0874, 0878, 0901, 0903, 0905, 0908, 0909, 0910, 0911, 0924, 0949, 0958, 1014.
  - Comment closers (C2-B-109): `docs/upgrade-0-2/comments.md`, 0888, 0933, 0943, 0969.
  - Attribute value in italics or bold (C2-I-035): 0771, 0776, 0781.
  - Attributes in a heading or caption (C2-I-036): 0870 (cloned heading), 0890.
- One result is worse: in 0943 a `%%%` in a line block opens a comment that no longer closes in its sample, so four more lines of text below it take the color of the sample (13 instead of 9). In `comments.md` the same effect went from 132 lines to 114. Such a comment ran past its sample before this branch too.

## Changelog lines

- The live preview always shows the newest text, also when an edit comes before the page has loaded or an older render finishes late.
- A table copied from a web page keeps its alignment, links and bold text.
- A table copied from Google Sheets, or one with an empty first column, gets its header row.
- A chart that cannot be drawn shows its source in the preview.
- A colon followed by a tab is colored as text.
- A comment block closes only at a line of percent signs that is at least as long as its first line.
- A `#` line below a leaf extension with text behind it, an include without its space or a snippet with an id is colored as text.
- A slash or star in an attribute value no longer ends italics or bold.
- List markers behind another marker, as in `: - item`, are colored.
- Attributes behind bold, italics, code and links in a heading are colored.

## Still open

- Grammar: a comment block opened on the line of a definition or a footnote (`: %%%`) is not colored as a comment; the engine hides it.
- Grammar: a closer at column 0 for a comment opened in a list item (`- %%%`, text, `%%%`) opens a new comment, because the item ends first. The engine closes it (C2-B-109).
- Grammar: `[^1]:` followed by a tab still has its colon colored. An existing test expects this, and the task does not name it. The heading below it is right.
- Scanner: an id in an attribute line above `{$v}: 1` makes it a paragraph in the engine, the scanner still reads a definition.
- Paste: a spreadsheet copy of a single column gets no header row, as before.
- A `%%%` left open in a Carve sample colors the text below the sample.

DONE
