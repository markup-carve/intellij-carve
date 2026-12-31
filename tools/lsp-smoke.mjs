import { spawn } from 'node:child_process';
import { resolve } from 'node:path';

const server = process.argv[2];
if (!server) {
  console.error('Usage: node tools/lsp-smoke.mjs <server.js>');
  process.exit(64);
}
const child = spawn(process.execPath, [resolve(server), '--stdio'], { stdio: ['pipe', 'pipe', 'pipe'] });
let buffer = Buffer.alloc(0);
let nextId = 1;
const pending = new Map();
let stderr = '';
const timer = setTimeout(() => fail('Timed out after 20 seconds'), 20_000);
child.stderr.on('data', chunk => { stderr += chunk.toString(); });
child.on('error', error => fail(error.message));
child.on('exit', (code, signal) => {
  if (pending.size) fail(`Server exited early (${code ?? signal}): ${stderr}`);
  clearTimeout(timer);
});
function fail(message) {
  clearTimeout(timer);
  child.kill();
  console.error(message);
  process.exit(1);
}
function send(message) {
  const body = Buffer.from(JSON.stringify({ jsonrpc: '2.0', ...message }));
  child.stdin.write(`Content-Length: ${body.length}\r\n\r\n`);
  child.stdin.write(body);
}
function request(method, params) {
  const id = nextId++;
  send({ id, method, params });
  return new Promise((resolveResult, rejectResult) => pending.set(id, { resolveResult, rejectResult }));
}
child.stdout.on('data', chunk => {
  buffer = Buffer.concat([buffer, chunk]);
  while (true) {
    const split = buffer.indexOf('\r\n\r\n');
    if (split < 0) return;
    const match = /^Content-Length:\s*(\d+)$/im.exec(buffer.subarray(0, split).toString());
    if (!match) fail('Missing Content-Length header');
    const end = split + 4 + Number(match[1]);
    if (buffer.length < end) return;
    const message = JSON.parse(buffer.subarray(split + 4, end).toString());
    buffer = buffer.subarray(end);
    if (message.method && message.id !== undefined) {
      const result = message.method === 'workspace/configuration'
        ? Array((message.params?.items ?? []).length).fill(null) : null;
      send({ id: message.id, result });
    } else if (message.id !== undefined && pending.has(message.id)) {
      const handler = pending.get(message.id);
      pending.delete(message.id);
      message.error ? handler.rejectResult(new Error(JSON.stringify(message.error))) : handler.resolveResult(message.result);
    }
  }
});
try {
  const { capabilities } = await request('initialize', {
    processId: process.pid, rootUri: null,
    capabilities: { workspace: { fileOperations: { willRename: true, didRename: true } } },
  });
  const operations = capabilities.workspace?.fileOperations;
  if (!operations?.willRename || !operations?.didRename) fail('Missing workspace file rename support');
  if (!capabilities.renameProvider) fail('Missing symbol rename support');
  send({ method: 'initialized', params: {} });
  const uri = 'file:///smoke/table.crv';
  send({ method: 'textDocument/didOpen', params: { textDocument: {
    uri, languageId: 'carve', version: 1, text: '| a | bb |\n|---|---|\n| ccc | d |\n',
  } } });
  const actions = await request('textDocument/codeAction', {
    textDocument: { uri },
    range: { start: { line: 0, character: 0 }, end: { line: 2, character: 11 } },
    context: { diagnostics: [] },
  });
  const titles = (actions ?? []).map(action => action.title);
  console.log(`Code actions: ${titles.join(', ') || '(none)'}`);
  if (!titles.includes('Align table')) fail('Missing Align table code action');
  const linkUri = 'file:///smoke/link.crv';
  send({ method: 'textDocument/didOpen', params: { textDocument: {
    uri: linkUri, languageId: 'carve', version: 1, text: '= Intro\n\nSee [the intro](#Intro) and *strong*.\n',
  } } });
  const hover = await request('textDocument/hover', { textDocument: { uri: linkUri }, position: { line: 2, character: 21 } });
  if (!hover?.contents) fail('Missing hover on a fragment link');
  const definition = await request('textDocument/definition', { textDocument: { uri: linkUri }, position: { line: 2, character: 21 } });
  const targets = [definition ?? []].flat();
  console.log(`Definition: ${JSON.stringify(targets.map(t => t.range ?? t.targetRange))}`);
  if (!targets.some(t => (t.uri ?? t.targetUri) === linkUri && (t.range ?? t.targetRange).start.line === 0)) {
    fail('Fragment link definition does not resolve to the heading');
  }
  // The preview engine links `</#id>` to the figure here, the first host of the id, so the server has to as well.
  const sharedUri = 'file:///smoke/shared-id.crv';
  send({ method: 'textDocument/didOpen', params: { textDocument: {
    uri: sharedUri, languageId: 'carve', version: 1,
    text: '{#id}\n![a](a.png)\n^ Figure #: One\n\n{#id}\n= Head\n\nSee </#id>.\n',
  } } });
  const shared = [await request('textDocument/definition', { textDocument: { uri: sharedUri }, position: { line: 7, character: 8 } }) ?? []].flat();
  if ((shared[0]?.range ?? shared[0]?.targetRange)?.start.line !== 1) fail(`Cross-reference does not resolve to the figure: ${JSON.stringify(shared)}`);
  // The preview engine expands a snippet inside a caption, so its cross-reference counts as a reference.
  const captionUri = 'file:///smoke/caption-snippet.crv';
  send({ method: 'textDocument/didOpen', params: { textDocument: {
    uri: captionUri, languageId: 'carve', version: 1,
    text: '{$ref}: </#X>\n\n= X\n\n![pic](pic.png)\n^ Figure #: {{ $ref }}',
  } } });
  const captionRefs = await request('textDocument/references', {
    textDocument: { uri: captionUri }, position: { line: 2, character: 2 }, context: { includeDeclaration: false },
  }) ?? [];
  if (captionRefs.length !== 1 || captionRefs[0].range.start.line !== 0) fail(`Caption snippet reference is missing: ${JSON.stringify(captionRefs)}`);
  let listCount = 0;
  async function outdent(text, lines) {
    const uri = `file:///smoke/list-${listCount++}.crv`;
    send({ method: 'textDocument/didOpen', params: { textDocument: { uri, languageId: 'carve', version: 1, text } } });
    return request('workspace/executeCommand', { command: 'carve.listIndent', arguments: [{ uri, lines, direction: 'outdent' }] });
  }
  function applied(text, edits) {
    const rows = text.split('\n');
    for (const { range, newText } of [...edits].sort((a, b) => b.range.start.line - a.range.start.line)) {
      const row = rows[range.start.line];
      rows[range.start.line] = row.slice(0, range.start.character) + newText + row.slice(range.end.character);
    }
    return rows.join('\n');
  }
  // One answer per selected line, each up to the next selected sibling that moves on its own.
  const many = '- parent\n' + Array.from({ length: 180 }, (_, index) => `  ${index + 1}. item\n`).join('');
  const manyAnswers = await outdent(many, Array.from({ length: 180 }, (_, index) => index + 1));
  if (manyAnswers?.length !== 180 || manyAnswers.some(answer => answer?.length !== 1)) {
    fail(`Outdent of 180 selected siblings answers with ${JSON.stringify(manyAnswers)?.length} characters`);
  }
  const quoted = '> - p\n>   1. a\n >   2. b\n>   3. c\n';
  const quotedAnswers = await outdent(quoted, [1, 2]);
  if (applied(quoted, (quotedAnswers ?? []).flat().filter(Boolean)) !== '> - p\n> 1. a\n > 2. b\n>    1. c\n') {
    fail(`Selected siblings with a shifted quote marker do not both move: ${JSON.stringify(quotedAnswers)}`);
  }
  // Whitespace inside a fence moves with the fence, or it would become part of the code.
  for (const [before, after] of [
    ['1. parent\n   - a\n   - b\n     ```\n     x\n     \n       \n     y\n     ```\n',
      '1. parent\n- a\n  - b\n    ```\n    x\n    \n      \n    y\n    ```\n'],
    ['- parent\n  1. a\n  2. b\n     ```\n     x\n       \n     y\n     ```\n',
      '- parent\n1. a\n   1. b\n      ```\n      x\n        \n      y\n      ```\n'],
  ]) {
    const answers = await outdent(before, [1]);
    const moved = applied(before, (answers ?? []).flat().filter(Boolean));
    if (moved !== after) fail(`Outdent changes the code of a sibling: ${JSON.stringify(moved)}`);
  }
  const rowsUri = 'file:///smoke/rows.crv';
  const rows = '| a | 1 |\n| b | 2 | %% two\n| c | 3 |\n';
  send({ method: 'textDocument/didOpen', params: { textDocument: { uri: rowsUri, languageId: 'carve', version: 1, text: rows } } });
  const rowActions = await request('textDocument/codeAction', {
    textDocument: { uri: rowsUri },
    range: { start: { line: 1, character: 2 }, end: { line: 1, character: 2 } },
    context: { diagnostics: [] },
  });
  const moveUp = (rowActions ?? []).find(action => action.title === 'Move table row up');
  const edits = moveUp?.edit?.changes?.[rowsUri] ?? [];
  if (edits.length !== 1) fail('Missing Move table row up action with one edit');
  const offset = ({ line, character }) => rows.split('\n').slice(0, line).reduce((sum, text) => sum + text.length + 1, 0) + character;
  const moved = rows.slice(0, offset(edits[0].range.start)) + edits[0].newText + rows.slice(offset(edits[0].range.end));
  if (moved !== '| b | 2 | %% two\n| a | 1 |\n| c | 3 |\n') fail(`Row move lost its trailing comment: ${JSON.stringify(moved)}`);
  await request('shutdown', null);
  send({ method: 'exit' });
  child.stdin.end();
} catch (error) {
  fail(`LSP smoke failed: ${error.message}; ${stderr}`);
}
