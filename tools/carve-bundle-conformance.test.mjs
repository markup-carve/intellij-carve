import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import vm from 'node:vm'
import test from 'node:test'

const bundle = readFileSync(process.env.CARVE_BUNDLE_PATH ??
  new URL('../src/main/resources/js/carve.iife.js', import.meta.url), 'utf8')
const cases = JSON.parse(readFileSync(new URL('../src/test/resources/conformance-0.2.json', import.meta.url))).examples
const context = vm.createContext({ TextEncoder, TextDecoder, console })
vm.runInContext(bundle, context)
const render = vm.runInContext('carve.render', context)

test('the bundled renderer follows the pinned option-free render corpus', () => {
  for (const { id, input, html } of cases) {
    assert.equal(String(render(input)).trim(), html.trim(), id)
  }
})

test('vendored preview grammar keeps operators and braced closers separate', () => {
  const preview = vm.createContext({})
  const assets = new URL('../src/main/resources/preview-assets/', import.meta.url)
  for (const path of ['highlight/highlight.min.js', 'carve/highlightjs-carve.js']) {
    vm.runInContext(readFileSync(new URL(path, assets), 'utf8'), preview)
  }
  preview.hljs.registerLanguage('carve', preview.carveHljs)
  const cases = [
    ['{=a -->=}', '<span class="hljs-literal">--&gt;</span>=}'],
    ['{-a <=---} tail', '<span class="hljs-literal">&lt;=</span><span class="hljs-literal">--</span>-}</span> tail'],
    ['{=a <=--=} tail', '<span class="hljs-literal">&lt;=</span><span class="hljs-literal">--</span>=}</span> tail'],
    ['{-x !=--}', '<span class="hljs-literal">!=</span>--}'],
    ['{=x !=-=}', '<span class="hljs-literal">!=</span>-=}'],
    ['a >-- b', 'a &gt;<span class="hljs-literal">--</span> b'],
    ['a=-- b', 'a=<span class="hljs-literal">--</span> b'],
    ['a >---- b', 'a &gt;<span class="hljs-literal">----</span> b'],
    ['a <---- b', 'a &lt;---- b'],
    ['{=x--=}', '{=x<span class="hljs-literal">--</span>=}'],
    ['{=x---=}', '{=x<span class="hljs-literal">---</span>=}'],
    ['{=x----=}', '{=x<span class="hljs-literal">----</span>=}'],
    ['a -->> b', 'a <span class="hljs-literal">--&gt;</span>&gt; b'],
    ['a -->< b', 'a <span class="hljs-literal">--&gt;</span>&lt; b'],
    ['a --< b', 'a <span class="hljs-literal">--</span>&lt; b'],
    ['a -->- b', 'a <span class="hljs-literal">--&gt;</span>- b'],
    ['a--=b', 'a<span class="hljs-literal">--</span>=b'],
    ['a---=b', 'a<span class="hljs-literal">---</span>=b'],
    ['a-->!b', 'a<span class="hljs-literal">--&gt;</span>!b'],
    ['a!-->b', 'a!<span class="hljs-literal">--&gt;</span>b'],
    ['a<--!b', 'a<span class="hljs-literal">&lt;--</span>!b'],
  ]
  for (const [source, expected] of cases) {
    assert.ok(preview.hljs.highlight(source, { language: 'carve' }).value.includes(expected), source)
  }
  for (const source of ['>no space\n+', '-\titem\n+']) {
    assert.ok(!preview.hljs.highlight(source, { language: 'carve' }).value.includes('<span class="hljs-punctuation">+</span>'), source)
  }
})

test('shipped Carve grammar scopes exact arrows and leaves comparisons plain', () => {
  const preview = vm.createContext({})
  const assets = new URL('../src/main/resources/preview-assets/', import.meta.url)
  for (const path of ['highlight/highlight.min.js', 'carve/highlightjs-carve.js']) {
    vm.runInContext(readFileSync(new URL(path, assets), 'utf8'), preview)
  }
  preview.hljs.registerLanguage('carve', preview.carveHljs)
  const highlight = source => preview.hljs.highlight(source, { language: 'carve' }).value

  const arrows = [
    '<--->', '<-->', '<---', '<--', '--->', '-->',
    '<===>', '<==>', '<===', '<==', '===>', '==>',
  ]
  for (const arrow of arrows) {
    const escaped = arrow.replaceAll('<', '&lt;').replaceAll('>', '&gt;')
    assert.ok(highlight(`a ${arrow} b`).includes(`<span class="hljs-literal">${escaped}</span>`), arrow)
  }
  for (const plain of ['<=>', '<->', '!==']) {
    assert.equal(highlight(`a ${plain} b`), `a ${plain.replaceAll('<', '&lt;').replaceAll('>', '&gt;')} b`)
  }
  assert.ok(highlight('a >-- b').includes('&gt;<span class="hljs-literal">--</span>'))
  assert.ok(highlight('a >--> b').includes('&gt;<span class="hljs-literal">--&gt;</span>'))
  assert.ok(highlight('a -==> b').includes('-<span class="hljs-literal">==&gt;</span>'))
  assert.equal(highlight('a !------> b'), 'a !------&gt; b')
  assert.ok(highlight('{-a --->--}').includes('<span class="hljs-literal">---&gt;</span>--}'))
  assert.ok(highlight('{*a --->=} b*}').includes('<span class="hljs-literal">---&gt;</span>=} b'))
})

test('only an odd backslash run escapes the start of a refused arrow', () => {
  const preview = vm.createContext({})
  for (const file of ['highlight/highlight.min.js', 'carve/highlightjs-carve.js']) {
    const asset = new URL('../src/main/resources/preview-assets/' + file, import.meta.url)
    vm.runInContext(readFileSync(asset, 'utf8'), preview)
  }
  preview.hljs.registerLanguage('carve', preview.carveHljs)
  for (let count = 0; count <= 8; count++) {
    for (const shaft of ['----', '------', '--------']) {
      const source = 'a ' + '\\'.repeat(count) + '<' + shaft + ' b'
      const html = preview.hljs.highlight(source, { language: 'carve' }).value
      assert.equal(html.includes('hljs-literal'), count % 2 === 1, source)
    }
  }
})

test('Markdown list imports keep colon markers literal', () => {
  const options = vm.runInContext('({ from: "gfm" })', context)
  for (const item of ['::: warning', ':: term']) {
    const input = '- ' + item + '\n- next\n'
    assert.equal(context.carve.importers.importDocument(input, options).source, '- \\' + item + '\n- next\n')
  }
})

test('fence fixes respect stacked attributes and bare-dot list indentation', () => {
  const { fix } = context.carve
  assert.equal(fix('{data-highlight=2}\n{.x}\n```js {1} showLineNumbers\na\nb\n```\n').output,
    '{data-highlight=2}\n{.x .line-numbers}\n```js\na\nb\n```\n')
  assert.equal(fix('. ```js showLineNumbers\n  a\n  ```\n').output,
    '. {.line-numbers}\n  ```js\n  a\n  ```\n')
})

test('a bare address keeps its closing brackets and its fragment', () => {
  const preview = vm.runInContext('(source) => carve.renderPreview(carve.decorateLinks(carve.parse(source)), {})', context)
  const link = url => `<a href="${url}" rel="noopener noreferrer" target="_blank">${url}</a>`
  const site = 'https://example.org/'
  const cases = [
    [`${site}Function_(mathematics)`, link(`${site}Function_(mathematics)`)],
    [`(see ${site}a)`, `(see ${link(`${site}a`)})`],
    [`(see ${site}a_(b)).`, `(see ${link(`${site}a_(b)`)}).`],
    [`${site}a).b).`, `${link(`${site}a).b`)}).`],
    ['http://[::1] now', `${link('http://[::1]')} now`],
    ['http://[2001:db8::1].', `${link('http://[2001:db8::1]')}.`],
    ['(http://[::1])', `(${link('http://[::1]')})`],
    ['http://[::1]:8080/a_(b)', link('http://[::1]:8080/a_(b)')],
    [`[see ${site}a]`, `[see ${link(`${site}a`)}]`],
    [`[see ${site}a_(b)].`, `[see ${link(`${site}a_(b)`)}].`],
    [`${site}#section`, link(`${site}#section`)],
    [`(${site}#section), then`, `(${link(`${site}#section`)}), then`],
    [`${site}a_(b)/#c%20d.`, `${link(`${site}a_(b)/#c%20d`)}.`],
    [`${site}D.C.#History`, link(`${site}D.C.#History`)],
    [`${site}#a/#b/#c`, link(`${site}#a/#b/#c`)],
    [`${site}#a x ${site}#b`, `${link(`${site}#a`)} x ${link(`${site}#b`)}`],
  ]
  for (const [source, html] of cases) assert.equal(String(preview(source)).trim(), `<p>${html}</p>`, source)

  const tags = [`${site} #tag`, `${site}\n#tag`, `(${site}a)#tag`, `(${site}#a)#tag`, 'http://#tag', '#tag/#other']
  for (const source of tags) assert.match(String(preview(source)), /<strong>#(tag|other)<\/strong>/, source)
})

// GraalJS has no TextEncoder, so there the bundle runs on its own polyfill.
const bare = vm.createContext({})
vm.runInContext(bundle, bare)

test('the bundle formats and renders without a host TextEncoder', () => {
  const format = vm.runInContext('carve.format', bare)
  const hostFormat = vm.runInContext('carve.format', context)
  const bareRender = vm.runInContext('carve.render', bare)
  // The engine takes another path from 128 characters on, and reads chunks of 4096 there.
  for (const length of [126, 127, 128, 129, 4095, 4096, 4097]) {
    for (const last of ['a', 'é', '€', '😀']) {
      const source = 'a'.repeat(length - last.length) + last
      for (const input of [source, source + '\n']) {
        const label = `${input.length} characters with ${last}`
        assert.equal(format(input), hostFormat(input), label)
        assert.equal(String(bareRender(input)), String(render(input)), label)
      }
    }
  }
})

test('the TextEncoder polyfill fills a target like the platform does', () => {
  const encoder = vm.runInContext('new TextEncoder()', bare)
  const target = vm.runInContext('(size) => new Uint8Array(size)', bare)
  for (const source of ['', 'abc', 'aé', 'a€b', 'a😀b', '😀😀', '\ud83d', 'a\ude00b', '\ud83d\ud83d\ude00']) {
    for (let size = 0; size <= 10; size++) {
      const expected = new Uint8Array(size)
      const want = new TextEncoder().encodeInto(source, expected)
      const actual = target(size)
      const got = encoder.encodeInto(source, actual)
      const label = `${JSON.stringify(source)} into ${size} bytes`
      assert.deepEqual([got.read, got.written], [want.read, want.written], label)
      assert.deepEqual([...actual], [...expected], label)
    }
  }
})

test('an html table with a width on a later column imports without an attribute line', () => {
  const html = '<table><colgroup><col><col style="width:30%"></colgroup><tr><td>a</td><td>b</td></tr></table>'
  const { source, diagnostics } = vm.runInContext('carve.importers.importDocument', context)(html, { from: 'html' })
  assert.equal(source, '| a | b |\n')
  assert.deepEqual([...diagnostics].map(({ code, path }) => `${code} ${path}`), ['field-unspellable /children/0/columns'])
})

test('the preview links the hosts that tools/lsp-smoke.mjs expects from the server', () => {
  const shared = String(render('{#id}\n![a](a.png)\n^ Figure #: One\n\n{#id}\n= Head\n\nSee </#id>.\n'))
  assert.ok(shared.includes('<a href="#id">Figure 1</a>'), shared)
  const caption = String(render('{$ref}: </#X>\n\n= X\n\n![pic](pic.png)\n^ Figure #: {{ $ref }}'))
  assert.ok(caption.includes('<figcaption>Figure 1: <a href="#X">X</a></figcaption>'), caption)
})
