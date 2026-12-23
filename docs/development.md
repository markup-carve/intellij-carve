# Development

## Building

Use the committed Gradle wrapper (`./gradlew`); it pins the Gradle version:

```bash
./gradlew buildPlugin           # -> build/distributions/intellij-carve-*.zip
./gradlew test                  # run unit tests (incl. the GraalJS render test)
./gradlew verifyPluginStructure # plugin structure verification
./gradlew verifyPlugin          # IntelliJ Plugin Verifier, across the IDEs in build.gradle.kts
./gradlew runIde                # launch a sandbox IDE with the plugin
```

Install the built zip via **Settings → Plugins → Install Plugin from Disk**.

## Project structure

```
src/main/
  kotlin/org/markupcarve/carve/
    CarveLanguage.kt, CarveFileType.kt, CarveIcons.kt
    CarveConverter.kt        # GraalJS (carve-js) + PHP routing
    CarvePhpConverter.kt     # carve-php CLI
    preview/                 # split editor, preview panel, tool window
    settings/                # renderer settings + UI
    actions/                 # export-to-HTML, toggle-preview
  resources/
    META-INF/plugin.xml
    lsp/                     # bundled carve-js language server (generated)
    kotlin/org/markupcarve/carve/lsp/  # lsp4ij factory + connection provider
    textmate/                # TextMate bundle (package.json, grammar, language config)
    js/carve.iife.js         # bundled carve-js renderer (generated)
    preview-assets/          # highlight.js, Chart.js, MathJax, Mermaid (generated)
    icons/, liveTemplates/
tools/build-carve-bundle.sh   # regenerates js/carve.iife.js
tools/build-lsp-bundle.sh     # regenerates lsp/server.js
tools/build-engine-bundles.sh # rebuilds both and checks engine commits
tools/vendor-preview-assets.sh # regenerates resources/preview-assets
tools/check-carve-css-drift.sh # the vendored carve-css layers are the newest release
tools/generate-fence-languages.mjs # regenerates the per-language fence rules from tools/fence-languages.json
tools/check-fence-languages-drift.sh # the vendored fence-language table matches carve-grammars
tools/preview-offline-probe.mjs # browser check: the preview renders with no network
tools/preview-css-probe.mjs   # browser check: the stylesheet rules reach what they claim
```

## Bundled renderer (carve.iife.js)

The default preview/export engine runs the bundled `carve.iife.js` on GraalJS.
It is an IIFE build of [`@markup-carve/carve`](https://github.com/markup-carve/carve-js)
from `tools/carve-bundle-entry.js`, exposing a global `carve` with the Carve 0.2
root API (`parse`, `render`, `write`, `includeDependencies`, ...), the standard
extensions as `carve.extensions`, the Markdown, plain text and ANSI exports as
`carve.exporters`, the importers as `carve.importers`, and the plugin's
`carve.decorateLinks` transform (bare URLs and off-site links).

The bundle is generated from a tagged local checkout and committed. To refresh it:

```bash
# carve-js checked out as a sibling, already built (npm ci && npm run build)
tools/build-carve-bundle.sh ../carve-js
```

A second argument writes the bundle somewhere else instead of over the vendored
one. `engine-drift.yml` uses it to build a throwaway REFERENCE bundle from
carve-js `main` through this same recipe, so it can report how much of the
measured drift a rebuild here would actually fix:

```bash
tools/build-carve-bundle.sh ../carve-js /tmp/reference.iife.js
node tools/corpus-through-bundle.mjs src/main/resources/js/carve.iife.js \
  ../carve/tests/corpus --list --reference /tmp/reference.iife.js
```

`wrong=` is the vendored bundle against carve `main`; `reference_wrong=` is
carve-js `main` against the same corpus, which is upstream engine debt this repo
cannot close; `attributable=` is the difference, and the only one gated.

The `gradle test` task exercises this bundle under GraalJS, so a broken or
incompatible bundle fails CI.

## Bundled language server (lsp/server.js)

LSP features (diagnostics, completion, folding, document symbols, hover, code
actions, rename, formatting, code lenses) come from
[carve-lsp](https://github.com/markup-carve/carve-lsp), a Node stdio language
server, wired up through
[LSP4IJ](https://plugins.jetbrains.com/plugin/23257-lsp4ij). The compiled server
is bundled into the plugin as a single self-contained file
(`src/main/resources/lsp/server.js`, all dependencies inlined by esbuild) and
launched as `node lsp/server.js --stdio`. Only a `node` binary is needed at
runtime - no `node_modules` are shipped.

The server bundle is built from the pins in `tools/lsp-bundle/package.json`:
an exact npm version, or a carve-lsp commit while a needed fix has no release. The build stamps the source commits. The lockfile and generated `server.js` and
`VERSION` files are committed together. To rebuild the server on carve-lsp 0.2.4 with the 0.2.3 engine:

```bash
tools/bump-lsp-bundle.sh 0.2.4 0.2.3
```

The first argument pins `@markup-carve/carve-lsp`. The optional second argument
sets the `@markup-carve/carve` override. Keep that override at the same release
as the preview bundle's engine. The build script reads both installed packages,
stamps their npm `gitHead` commits, and warns if the engine commits differ.

Run `tools/check-lsp-bundle.sh` to rebuild from the lockfile, compare both
generated files byte for byte, and exercise the table alignment code action.
CI runs this same check. To rebuild without changing either pin, run
`tools/build-lsp-bundle.sh`.

## Regenerating both bundles together

Build the carve-js checkout first with `npm ci && npm run build`, then run
`tools/build-engine-bundles.sh ../carve-js`. It rebuilds the preview from that
checkout and the server from the npm pin, then checks that both headers name
the same carve-js commit. Update the override with `tools/bump-lsp-bundle.sh`
when the engine release changes.

## Vendored carve-css layers (css/)

The preview styles the constructs no engine handler covers - `::: tree`,
`::: cards`, a gallery - from two of
[`@markup-carve/carve-css`](https://github.com/markup-carve/carve-css)'s layers,
`tokens.css` and `recipes.css`, copied into `src/main/resources/css/`. The copy
is deliberate: the plugin ships its resources inside the jar and has no npm step
at build time, so there is nothing to resolve the package against. The remaining
layers (`core.css`, `extensions.css`, `print.css`) are not vendored - the inline
stylesheet in `CarvePreviewHtml` covers that ground, and on tab panels and
highlights it is ahead of the published package.

`css/UPSTREAM` records the release each layer came from and a SHA-256 per file.
Two checks read it, and they are split the way the preview-assets checks are:

```bash
./gradlew test --tests '*CarveCssResourcesTest*'   # offline: edited in place?
tools/check-carve-css-drift.sh                     # network: a newer release?
```

The offline one also fails when the inline stylesheet reads a `--carve-*` with
no fallback that nothing defines, which is how a refresh that drops a token gets
caught. The network one runs daily in `grammar-drift.yml` rather than inside `test`
or on pull requests.

To refresh: `npm pack @markup-carve/carve-css@<version>`, copy `src/tokens.css`
and `src/recipes.css` over the vendored files, keep the seven-line provenance
header with the new version and the release tag's commit, and update `UPSTREAM`.
Take the bytes from the published tarball or a verified tag, never from a URL.
Then read what the new text changes - a layer that is only half right for the
preview is a review, not a copy.

### Proving a rule reaches what it claims

The preview is a JCEF browser, so a rule that looks right in the source and
never applies is invisible to any assertion on the CSS text. That was the whole
of #224: a gallery tile rule reaching an image nested arbitrarily deep, and a
promoted block image left inline. Computed styles out of headless Chromium are
the closest measurement outside the IDE:

```bash
./gradlew test --tests '*CarveCssProbePageTest*'   # writes build/preview-css-probe/index.html
node tools/preview-css-probe.mjs
```

Out of CI for the same reason the offline probe is: it needs a browser download.

## Preview browser assets (preview-assets/)

The preview page loads highlight.js, Chart.js, MathJax and Mermaid. All four are
vendored rather than fetched, so the preview renders offline and never makes an
outbound request from the user's IDE.

```bash
tools/vendor-preview-assets.sh
```

Versions are pinned in the script, one variable per package; bumping one is an
edit there followed by a re-run. The script rewrites `preview-assets/INDEX` (a
`sha256 size path` line per file) but leaves `VENDOR.md`, whose version table is
updated by hand. `CarvePreviewAssetsTest` checks the tree against `INDEX` both
ways, so a hand-edited or unindexed file fails the build.

A browser cannot read a jar, so `CarvePreviewAssets` unpacks the tree at run time
into `<system path>/carve/preview-assets/<digest of INDEX>` and the page
references it by `file://` URL. The digest in the path is what makes a plugin
update pick up new bytes instead of finding a stale directory.

### Proving it still works offline

`CarvePreviewHtmlTest` asserts the generated page contains no remote URL and that
every `src`/`href` resolves to a file that exists. That cannot show the page
still *renders*, so:

```bash
./gradlew test --tests '*CarvePreviewHtmlTest*'   # writes build/preview-probe/index.html
node tools/preview-offline-probe.mjs
```

The probe loads the very bytes `CarvePreviewHtml` produced in Chromium with every
non-`file://` request aborted, and checks that code is highlighted, a chart drew,
math typeset with its webfonts loaded, a diagram rendered, and both clipboard
fallbacks report success. Every check runs under the page's Content Security
Policy, so a vendored library that starts needing `eval` or an inline script
fails here as a console error. It also loads `build/preview-probe/attack.html`, a
page holding a `<script>`, an `onerror` handler and an `iframe srcdoc`, and checks
that none of them ran. It needs Playwright's Chromium
(`npx playwright install chromium`) and is deliberately not wired into `check`.

## TextMate grammar

Headings and captions use generated copies of the shared inline rules whose
regions end on the current line. After editing an inline rule, run
`node tools/generate-line-inline.mjs`. Its `--check` mode detects stale copies,
and `CarveLineInlineGenerationTest` verifies the same invariant without Node.
The generated `line-inline-*` helpers are excluded from the upstream rule-name
comparison; the shared source rules remain part of that comparison.

Editor syntax highlighting uses the TextMate bundle in
`src/main/resources/textmate/`. The grammar (`carve.tmLanguage.json`) is
committed here and is *related to* - but deliberately not identical to -
[vscode-carve](https://github.com/markup-carve/vscode-carve)'s copy (scope
`source.carve`).

Three differences are by design:

1. **Scope names.** This plugin uses `keyword.control.*` where vscode-carve uses
   `punctuation.definition.*`, because the IDE's TextMate bridge colours
   `keyword.control.*` out of the box. Suffixes are kept identical.
2. **Plugin-only rules.** `opener-attribute-run` scopes the `{...}` run that
   closes a fence or div opener; vscode-carve's opener rules refuse such a line.
   `cross-reference` was listed here until it was measured: vscode-carve
   highlights `</#id>` too, inside its `autolink` rule, so it is a grouping delta
   like the ones below.
3. **Rule grouping.** Each side splits some constructs into their own repository
   rule where the other folds them into a broader one, and the grouping delta
   runs both ways. Upstream reaches a block opener written on a list item's own
   marker line with a `\G`-anchored alternative inside the shared
   `-behind-a-container-prefix` rule; this grammar splits that half into its own
   `-on-marker-line` rule that matches the whole line. They predate the list
   region below, which is now a place a `\G` rule could sit; nothing has been
   refactored onto it. The constructs are highlighted the same either way.

`#lists` opens a begin/end REGION for a bullet or ordered item, so a block
opener written at the item's **body column** can be reached from inside the item
and nowhere else. A fence indented at document level or in a div body is a
fenced block too, through `#code-block-at-an-indent`, as carve-js and the corpus
render it. The region carries no scope of its own - the marker keeps its scopes
through `beginCaptures` 0 and the body tokenizes through `$self` - so nothing
else about a list changed.

Because of that, the grammar must **never** be overwritten with the upstream
file - doing so would rewrite every scope name and delete the plugin-only rules.
Port upstream changes by hand. Three read-only checks measure what is left, and
they answer different questions:

```bash
gradle checkGrammarDrift          # upstream constructs this grammar is missing
gradle checkGrammarDeclarations   # declarations above that stopped being true
gradle checkGrammarConstructs     # each declaration measured over its fixture
```

`checkGrammarDrift` fails only on upstream rules with no local counterpart -
port those by hand, or, when a broader local rule already covers the construct,
declare it in `upstreamRulesCoveredLocally` **and name a fixture**. Some upstream
rules never fire in the IDE's TextMate engine (they rely on `applyEndPatternLast`,
a variable-length lookbehind or a capture-only include), so there is nothing to
compare span by span. Those go in `upstreamRulesUnrunnableHere`, naming the local
rule that highlights the construct: the check asserts that the upstream rule
still owns nothing in the fixture and that the local rule owns the construct.
`checkGrammarDeclarations` fails when a claim in `build.gradle.kts` has stopped
describing upstream by NAME - a declared rule that has appeared or vanished on
the other side, or a fixture that does not exist.

`checkGrammarConstructs` is the one that measures the claim itself, because the
name check cannot: it never asks whether upstream highlights the same CONSTRUCT
under a different rule name, and a factoring difference is exactly where the
names diverge. It drives both grammars over each declaration's fixture through
the same engine and asserts that upstream highlights nothing a plugin-only rule
owns, everything a grouped rule owns, and that this grammar highlights
everything an upstream rule declared covered owns, and that an upstream rule
declared unrunnable still owns nothing while its local rule owns the construct.
Attribution comes from
loading the declared rule with its scope names rewritten to a probe scope, so
the spans are the ones that rule actually won.

Every declaration therefore **names a fixture in
`src/test/resources/fixtures/`**, and the fixture has to contain the construct:
an entry pointing at an unrelated but well-covered fixture fails.

All three read the vscode-carve release pinned in `upstreamGrammarRef`
(`build.gradle.kts`). `.github/workflows/grammar-drift.yml` gates them against
that pin daily and on every pull request that touches the grammar, its fixtures
or `build.gradle.kts`, and fails daily once vscode-carve publishes a release the
pin has not reached: port or declare the new rules, then move the pin. A second
job runs them against vscode-carve main and only reports the drift. Without a
fetched upstream grammar the construct arms SKIP rather than pass.

## Carve 0.2 highlighter conformance

The `spec` submodule pins the Carve 0.2 conformance data at
`spec/spec/0.2/conformance/`. Clone with submodules or run
`git submodule update --init spec` in an existing checkout.

`CarveBundleCorpusTest` renders every option-free render example through the
vendored GraalJS bundle and compares its HTML with the spec. `CarveCorpusSnapshotTest`
tokenizes the same inputs with the IDE TextMate engine and compares each token
stream with `src/test/resources/conformance-tokens/<example-id>.tokens`.
`CarveCorpusCoverageMatrixTest` checks the complete example population, the
vendored subset against the pinned JSON, and the snapshot filenames. This
replaces the 0.1 category matrix, since 0.2 cases have stable example IDs and
no category slugs.

After a grammar change, regenerate the token goldens and review the diff:

```bash
./gradlew test --tests "*CarveCorpusSnapshotTest" -Dcarve.updateGoldens=true
```

To move the spec pin, update the vendored render subset, regenerate any changed
token goldens, and run the corpus tests:

```bash
git -C spec fetch origin main && git -C spec checkout origin/main
node tools/vendor-conformance.mjs spec
./gradlew test --tests "*CarveCorpus*" -Dcarve.updateGoldens=true
```

## Publishing

Releases are automated through the GitHub Actions Release workflow. Dispatch it from
`main` with version `X.Y.Z`. Its build and release-note gates run first; the
`release` environment approval precedes tag creation and Marketplace publication.

### Release checklist

1. Update `version` in `build.gradle.kts` and prepare a draft GitHub release
   for `X.Y.Z`, then merge the release branch.
2. Dispatch the Release workflow on `main` with `version` set to `X.Y.Z`.
3. Review the gates and approve the `release` environment. The workflow creates
   the tag, publishes the plugin, attaches `intellij-carve-X.Y.Z.zip` to the
   release, then publishes the release notes.

The `PUBLISH_TOKEN` secret (a JetBrains Marketplace token from
https://plugins.jetbrains.com/author/me/tokens) must be configured in the
repo settings.
