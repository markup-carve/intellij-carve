# Cloud report: intellij-carve on carve-js 0.2.5

Base: `release/0.2.4` at `f0f187e83` (had not moved). Branch: `prep025/intellij-carve`, code head `38209b7d16013888fdcd6196242ecca175b9702c` plus this file.
Release PR: #396. Nothing was pushed there, so there is no CI result yet. The carve-grammars pin did not move.

## The full Gradle suite did not run

The network refuses `download.jetbrains.com`, `cache-redirector.jetbrains.com`, `www.jetbrains.com` and `plugins.jetbrains.com`, so the IntelliJ platform and LSP4IJ cannot be downloaded and `./gradlew test` cannot start.
The Kotlin results below come from a separate Gradle project outside the repository. It compiles this repository's sources and tests that need no running IDE, against the real GraalJS 24.2.1 and small stand-ins for IDE and LSP4IJ classes.

Not run, needs CI:
- `CarvePastePlatformTest` (named in the task), `CarveListIndentHandlerTest`, `CarveFileMoveTest` and every other platform test
- the plugin build, `verifyPluginStructure` and `verifyPlugin`

## What changed

1. **Engine 0.2.5** in the preview bundle, the server bundle and the analysis worker, with the lockfile, `VERSION`, `tools/lsp-smoke.mjs` and `docs/development.md`. Both bundles name carve-js `b4a577c84e29c6de55e021f8663a0d1855406244`.
2. **`TextEncoder.encodeInto` in `tools/graaljs-polyfill.js`**. It stops at a whole character when the target is full and writes U+FFFD for a lone surrogate.
3. **The four review findings:**
   - Shifted quote marker (P2): fixed in `CarveListIndent.kt`. Columns are compared behind the quote markers, and an item in a deeper quote is not a sibling.
   - Snippet in a caption (P2): gone with engine 0.2.5, verified. The preview now renders `Figure 1: <a href="#X">X</a>`, so the reference the server returns is right. No patch; both sides have a test.
   - Quadratic outdent answers (P2): fixed. The client sends one request with `lines`, and each answer stops at the next selected sibling that moves on its own.
   - Code in a fence of an adopted sibling (P3): fixed. Whitespace-only lines move with the fence.

   The last two are changes to the generated server, made by the new `tools/patch-lsp-list-indent.mjs`, which `tools/build-lsp-bundle.sh` runs. It stops the build if carve-lsp's code no longer matches. Both belong in carve-lsp; the patch can go once a release has them.

This is more than a pin move, so the review of the standing rules is due. It was skipped here as instructed.

## Tests

| What | Result |
|---|---|
| `node --test tools/*.test.mjs` | 13 of 13 (11 in `carve-bundle-conformance.test.mjs`, 4 of them new) |
| `tools/check-lsp-bundle.sh` (rebuild is byte-identical, then smoke test) | exit 0 |
| Kotlin subset in Gradle with GraalJS | 172 of 172, 0 skipped |
| carve-lsp's own list and format tests at its 0.2.5 commit with carve 0.2.5, with the list patch applied | 64 of 64 (64 of 64 without it) |
| `node --check` on `tools/*.mjs`, `bash -n` on the build script | clean |

The repository has no separate lint or type check task. Kotlin compilation covered the subset, including `CarveListIndentBackend.kt` against stand-ins for LSP4IJ.

Kotlin subset by class: CarveBundleProvenanceTest 6, CarveBundleCorpusTest 1, CarveImportTest 10, CarveConverterTest 19, TransferContentTest 14, CarveIncludeExpansionTest 9, CarveIncludeResolverTest 3, CarveIncludeRootTest 9, CarveIncludeWalkTest 16, CarvePreviewIncludesTest 12, CarveFlattenTest 14, CarveBundleTest 15, CarveListIndentTest 34, CarveMarkdownExportTest 3, NodeLocatorTest 7. No Kotlin expectation of the 0.2.3 engine had to change.

Seen failing without the fix:
- `encodeInto`: two Node tests, and in GraalJS `CarveConverterTest.testTheFormatterRunsOnTheBundledTextEncoder` with `TypeError: ENCODER.encodeInto is not a function`
- shifted quote marker: `CarveListIndentTest`, "a selected sibling behind a shifted quote marker keeps its own answer"
- quadratic answers and fence content: `tools/lsp-smoke.mjs`
- the HTML table: the Node test, against the 0.2.3 bundle. The same case in `CarveImportTest` was only run at 0.2.5.

Measurements:
- Outdent of 180 selected items: 1,644,536 bytes before, 17,711 after; 1.5 s before, 0.7 s after.
- 446 generated list selections, new server against the released answers: no difference except on whitespace-only lines. The released answers changed code in 242 of them, the new ones in none.

## Cross-reference patch (128 documents)

The script of the earlier 128-document check is not in the repository, so this is a new set: every ordered pair of 8 block kinds that share an id, with the link before and after them. It compares the host the preview names with the host of Go to Definition.

| Server | Preview | Same host |
|---|---|---|
| carve-lsp 0.2.5 + 0.2.5, no patch | 0.2.5 | 120 of 120 resolvable links |
| the same | 0.2.3 (control) | 102 of 120 |

In the other 8 documents only paragraphs and `:::` blocks carry the id. The preview shows `</#id>` as text there, and the server still offers a definition; the old pair did so in 6 of the 8.

The patch is no longer applied. `tools/patch-lsp-crossref.mjs` and `tools/patch-engine-bundle.mjs` are dead now and were left in.

## Repro of carve-js#7077

```
$ node _iife.mjs src/main/resources/js/carve.iife.js t.html
0.2.5
{
  tree: {
    type: 'document',
    astVersion: '3.0',
    children: [ [Object] ],
    extensions: [ [Object], [Object] ],
    data: { 'carve.source': [Object] }
  },
  source: '| a | b |\n',
  diagnostics: [
    {
      code: 'field-unspellable',
      severity: 'warning',
      channel: 'render-loss',
      message: 'Carve source cannot spell the field columns of a table node here',
      path: '/children/0/columns'
    }
  ],
  suppressedDiagnostics: 0
}
```

No `widths` line, the source starts with `| a | b |`, and the column loss is reported once. Before the change the same command printed `0.2.3` and `source: '{widths=,30}\n| a | b |\n'`.

## Points of the task that did not match

- The engine counts the newline: `carve.format('a'.repeat(127) + '\n')` is 128 characters and already failed. 126 plus the newline worked.
- Among the plugin's own paths tried here (render, HTML and Markdown import, and the 172 Kotlin tests), none reached `encodeInto`. Only `carve.format` did, which the plugin does not call on this bundle.
- The old bundle writes `{widths=,30}` without a backslash, as the repro section says; the "Why" section shows `\{widths=`.
- "No codex review: this is a pin move only" no longer holds, see above.

## Looked at, not built

- `CarveIncludeWalk.kt`: `MAX_REQUESTS` is 2000, the engine stops at 1,000 includes (`INCLUDE_COUNT`).
- `CarveIncludeWalk.kt`: `UNRESOLVED_CODES` has no `include-budget`, so an include refused for that limit is not listed as unresolved.
- `CarveConverter.kt`: `tableChart` is not in the preview's extension list, so it stays off.

## Still open

- The CI run with the platform tests, and the review of the final head.
- An outdent of 500 selected items takes about 3.3 s in the server (4.9 s before), over the handler's 2 second limit, so the default key runs. The time grows with the square of the selection.
- The polyfill's `TextEncoder.encode` still writes a lone surrogate as is, and its `TextDecoder` ignores `fatal` and `ignoreBOM`. Both were so before.

## For the coordinator

- PR body: "on engine 0.2.3", "`tools/patch-lsp-crossref.mjs` restores the 0.2.3 order" and "The bundled engine stays at 0.2.3 because of markup-carve/carve-js#7077" no longer hold. Correct them through the API.
- CHANGELOG line 38: only the server needs Node.js; the preview, import and paste run in GraalJS. Proposed: "The preview, import, paste and the bundled language server (carve-lsp 0.2.5) use Carve 0.2.5. The language server needs Node.js 20.19 or newer; on an older version the plugin names the version it found, and the language server stays off (#396)."
- Breaking candidates for the notes: at most 1,000 includes per document, and the changed target of `</#id>` on a shared id.
- No Fixes line for carve-js#7077: the released 0.2.3 plugin writes `{widths=,30}`, which has no visible effect.

DONE
