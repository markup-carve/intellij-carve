import { readFileSync, writeFileSync } from 'node:fs';

const path = process.argv[2];
if (!path) throw new Error('Usage: node tools/patch-lsp-copy.mjs <server.js>');
let source = readFileSync(path, 'utf8');
const replacements = [
  ['`#` through `######` create section headings.', '`=` through `======` create section headings.', 2],
  ['Carve uses underscores for underline: `_underlined_`.', 'Carve uses the braced form for underline: `{_underlined_}`.', 2],
  ['Carve uses tildes for strikethrough: `~removed~`.', 'Carve uses the braced form for strikethrough: `{~removed~}`.', 2],
  ['Carve highlight is a single equals: `=marked=` (use the forced form `{=marked=}` intraword).', 'Carve uses the braced form for highlight: `{=marked=}`.', 1],
];
for (const [before, after, expected] of replacements) {
  const count = source.split(before).length - 1;
  // carve-lsp 0.2.5 rewrote these texts, so there is nothing left to correct.
  if (count === 0) continue;
  if (count !== expected) throw new Error(`Expected ${expected} occurrences of ${before}, got ${count}`);
  source = source.replaceAll(before, after);
}
// LSP4IJ before 0.30.3 reports a wrong target path for a move, so CarveLspServer turns the handlers off there.
const capability = /^( {6}workspace: )(\{ fileOperations: \{ willRename: .*didRename: .*\}),$/gm;
if (source.match(capability)?.length !== 1) throw new Error('Review file rename support in carve-lsp');
source = source.replace(capability, '$1process.env.CARVE_FILE_RENAMES === "off" ? {} : $2,');
writeFileSync(path, source);
