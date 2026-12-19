import { readFileSync, writeFileSync } from 'node:fs'

// Compatibility fixes for the published 0.2.3 engine (markup-carve/carve-js#6663, markup-carve/carve#8344). esbuild renames local
// variables differently in the preview, server and worker.
const path = process.argv[2]
let source = readFileSync(path, 'utf8')
function replaceOnce(pattern, replacement) {
  if (source.match(pattern)?.length !== 1) throw new Error('Review Carve 0.2.3 bundle patch: ' + pattern)
  source = source.replace(pattern, replacement)
}

if (process.argv[3] === 'preview') {
  // Let the full importer escape Carve block markers in Markdown prose and lists.
  replaceOnce(/(function paragraph\d*\(input, line\d*, diagnostics\) \{\n)/g,
    '$1    if (input.startsWith(":")) return void 0;\n')
}

replaceOnce(/(const continuation\d* = prefix\.replace\(.*?\[\-\+\*\]\|)/g, '$1\\.|')

// Only walk lines within the parsed code block. A list marker on the first
// attribute line belongs to that block, but a preceding sibling does not.
replaceOnce(/^( *)const (previous\d*) = previousFenceLine\((bytes\d*), (lineStart\d*)\);\n( +const listEdit = .*\n) +const attached = codeBlocks\?\.some\(\((span\d*)\) => .*? > (marker\d*)\) \?\? false;\n( +const existing = priorFenceAttributes\(.*);$/gm,
  (_, indent, previous, bytes, start, listEdit, span, marker, existing) => [
    `const ${previous} = previousFenceLine(${bytes}, ${start});`,
    listEdit.trim(),
    `const block = codeBlocks?.find((${span}) => ${span}.start <= ${previous}.end && ${span}.end > ${marker});`,
    'const attached = block !== void 0;',
    existing.trim() + ';',
    `let prior = ${previous};`,
    'while (existing && prior.start > block.start) {',
    `  prior = previousFenceLine(${bytes}, prior.start);`,
    '  const keys = priorFenceAttributes(prior.text, prefix, false, prior.end >= block.start);',
    '  if (!keys) break;',
    '  for (const key of keys) existing.add(key);',
    '}',
  ].map(line => indent + line).join('\n'))

writeFileSync(path, source)
