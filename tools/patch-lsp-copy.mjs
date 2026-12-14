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
  if (count !== expected) throw new Error(`Expected ${expected} occurrences of ${before}, got ${count}`);
  source = source.replaceAll(before, after);
}
writeFileSync(path, source);
