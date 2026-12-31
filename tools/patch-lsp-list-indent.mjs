import { readFileSync, writeFileSync } from 'node:fs';

// Two changes to `carve.listIndent` in carve-lsp 0.2.5:
// - `lines` instead of `line` asks for a whole selection and returns one answer per line. An outdented item takes the
//   siblings below it along, so one request per line would return the same siblings again for every selected line.
// - A whitespace-only line moves with its item, because inside a fence its spaces are code.
const path = process.argv[2];
if (!path) throw new Error('Usage: node tools/patch-lsp-list-indent.mjs <server.js>');
let source = readFileSync(path, 'utf8');
function replaceOnce(pattern, replacement) {
  if (source.match(new RegExp(pattern, 'g'))?.length !== 1) throw new Error('Review list indent in carve-lsp: ' + pattern);
  source = source.replace(pattern, replacement);
}
replaceOnce(/function listIndentEdits\((\w+), (\w+), direction\) \{/, `function listIndentAnswers($1, lines, direction) {
  const answers = lines.map(() => null);
  const moving = new Set();
  // From the last line up: an item has to know which siblings below it move on their own.
  for (let at = lines.length - 1; at >= 0; at--) {
    answers[at] = listIndentEdits($1, lines[at], direction, moving);
    if (answers[at]) moving.add(lines[at]);
  }
  return answers;
}
function listIndentEdits($1, $2, direction, moving = new Set()) {`);
replaceOnce(/const adopted = (adoptSiblings\(.*), attached\);/, 'const adopted = $1, attached, moving);');
replaceOnce(/return adopted && (attachmentsKept\d*)\(adopted\.text\) \? adopted\.edits : result\.edits;/,
  'return adopted && $1(adopted.text) ? adopted.edits.filter((edit) => edit.range.start.line < adopted.stop) : result.edits;');
replaceOnce(/(function adoptSiblings\(.*), attached\) \{\n(.*const (siblings\d*) = .*;\n)/,
  '$1, attached, moving) {\n$2  const stop = $3.find((sibling) => moving.has(sibling.line))?.line ?? Infinity;\n  if ($3[0]?.line === stop) return null;\n');
replaceOnce(/(siblings\d*\.every\(\(sibling\) => .* \? \{ edits, text(?:: \w+)?) \} : null;/, '$1, stop } : null;');
replaceOnce(/( +)if \(level < shape\.quotes \|\| (\w+)\.slice\((\w+)\)\.trim\(\) === ""\)\n +continue;\n( +const width = .* : (shift\d*);\n)/,
  (match, pad, text, at, width, shift) => {
    const content = /< (content\d*) \?/.exec(width)[1];
    const line = /next\[(\w+)\] = \w+\.slice\(0, \w+\) \+ " "\.repeat\(width\)/.exec(source.slice(source.indexOf(match)))[1];
    return `${pad}if (level < shape.quotes) continue;
${pad}if (${text}.slice(${at}).trim() === "") {
${pad}  const blank = ${text}.length - ${at};
${pad}  if (tabbed || ${shift} === 0 || !/^ +$/.test(${text}.slice(${at}))) continue;
${pad}  const added = ${shift} > 0 && blank >= ${content} ? ${shift} : 0;
${pad}  const removed = ${shift} < 0 ? Math.max(0, Math.min(-${shift}, blank - ${content} - ${shift})) : 0;
${pad}  if (added === 0 && removed === 0) continue;
${pad}  edits.push({ range: { start: { line: ${line}, character: ${at} }, end: { line: ${line}, character: ${at} + removed } }, newText: " ".repeat(added) });
${pad}  next[${line}] = ${text}.slice(0, ${at}) + " ".repeat(blank + added - removed);
${pad}  continue;
${pad}}
${width}`;
  });
replaceOnce(/const \{ uri, line: (\w+), direction \} = args \?\? \{\};\n( +)if \(typeof uri !== "string" \|\| typeof \1 !== "number" \|\| (.*)\)\n +return null;\n( +const document = .*\n) +return document \? listIndentEdits\(document\.getText\(\), \1, direction\) : null;/,
  `const { uri, line: $1, lines, direction } = args ?? {};
$2if (typeof uri !== "string" || !(Array.isArray(lines) ? lines.every(Number.isInteger) : typeof $1 === "number") || $3)
$2  return null;
$4$2if (!document) return null;
$2return Array.isArray(lines) ? listIndentAnswers(document.getText(), lines, direction) : listIndentEdits(document.getText(), $1, direction);`);
writeFileSync(path, source);
