import { readFileSync, writeFileSync } from 'node:fs';

// carve-lsp 0.2.5 resolves `</#id>` the way carve-js 0.2.4 does: the first host in the document wins. Engine 0.2.3 takes
// headings first, then numbered hosts in registration order. Without this the server and the preview name different hosts.
const path = process.argv[2];
if (!path) throw new Error('Usage: node tools/patch-lsp-crossref.mjs <server.js>');
let source = readFileSync(path, 'utf8');
function replaceOnce(pattern, replacement) {
  if (source.match(new RegExp(pattern, 'g'))?.length !== 1) throw new Error('Review crossref order in carve-lsp: ' + pattern);
  source = source.replace(pattern, replacement);
}
// xrefWinner: the first registered host of an id stays the winner.
replaceOnce(/if \(!(known\d*) \|\| placeOf\d*\(winner\d*\) < placeOf\d*\(\1\)\)/, 'if (!$1)');
if (source.match(/const \{ registered, written \} = this\.hostOrders\(\);/g)?.length !== 1) throw new Error('Review elect in carve-lsp');
// elect: the same order between the hosts of one id.
replaceOnce(/return first\d*\(pool\d*\.filter\(.*\), \((\w+), (\w+)\) => precedes\d*\((written\d*), \1\.pos, \2\.pos\)\);/, statement => statement
  .replace(/=> (precedes\d*)\(written\d*, (\w+)\.pos, (\w+)\.pos\)\);$/, '=> $2.heading === $3.heading ? $1(registered, $2.pos, $3.pos) : $2.heading);'));
writeFileSync(path, source);
