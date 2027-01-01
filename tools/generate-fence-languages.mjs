#!/usr/bin/env node
// Writes the per-language fenced code rules into src/main/resources/textmate/carve.tmLanguage.json.
//
//   node tools/generate-fence-languages.mjs          rewrite the generated entries
//   node tools/generate-fence-languages.mjs --check  exit 1 when they are stale
//
// Each generated rule is a copy of a hand-written generic fence rule with its
// language capture narrowed to one language, so the fence, title, label and
// closer handling cannot drift from the generic rule.
//
// Ported from vscode-carve's tools/generate-fence-languages.mjs. Three deltas,
// all forced by the IDE rather than chosen:
//
//  * The three generic rules have this grammar's names, and the two container
//    variants are separate rules here where upstream keeps both in one.
//  * Kotlin is included under BOTH `source.kotlin` and `source.Kotlin` (IDE_SCOPES).
//  * No `embeddedLanguages` map. That is a VS Code manifest contribution, and
//    the IDE's TextMate bridge has no equivalent, so comment toggling and
//    brackets inside a fence stay Carve's.
//
// The file is spliced, never re-serialized: the rest of it keeps its own layout.

import { readFileSync, writeFileSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = dirname(dirname(fileURLToPath(import.meta.url)))
const grammarPath = resolve(root, 'src/main/resources/textmate/carve.tmLanguage.json')

// carve-grammars' fence-language table, vendored byte-for-byte and compared with
// upstream by tools/check-fence-languages-drift.sh.
const tablePath = resolve(root, 'tools/fence-languages.json')

// What this IDE needs on top of the table, which describes grammar formats and
// not any one editor.
const IDE_SCOPES = {
  // The IDE bundles a legacy-format Kotlin grammar whose scope has a capital K.
  kotlin: ['source.kotlin', 'source.Kotlin'],
}

// Table words are literal (`c++`, `c#`). No `\b` after them: the generic rule's
// own tail up to `$` already ends the word.
const escapeWord = (word) => word.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')

// [language id, escaped info-string words, grammar scopes to include]
//
// Rows without TextMate scopes are skipped, and rows sharing a language become
// one rule. A scope the IDE lacks (`source.toml` in a stock IDE) resolves to
// nothing, so that fence body stays flat but marked.
export function languages(table = JSON.parse(readFileSync(tablePath, 'utf8'))) {
  const byId = new Map()
  for (const { words, language, textmate } of table.languages) {
    if (!textmate) continue
    const seen = byId.get(language)
    if (seen && seen[2].join(' ') !== textmate.join(' ')) {
      throw new Error(`${language}: two rows name different TextMate scopes`)
    }
    if (seen) seen[1].push(...words.map(escapeWord))
    else byId.set(language, [language, words.map(escapeWord), textmate])
  }
  return [...byId.values()].map(([id, words, scopes]) => [id, words, IDE_SCOPES[id] ?? scopes])
}

// The optional info-string part of the generic rules: a language word
// (spec/0.2/data/line-shapes.json `language_word`) or a raw format. A generated
// rule makes the part required, or it would claim every fence with no language,
// and the lookahead keeps `ts` from matching the start of `tsx`.
const LANGUAGE_CLASSES = ['[#+\\-./0-9A-Za-z_]']
// A raw format is `=` and a letter, then letters, digits, `_` and `-` (`raw_format`).
const LANGUAGE_PART = (cls) => `(?: ?(=[A-Za-z][-0-9A-Za-z_]*(?![-0-9A-Za-z_])|${cls}+(?!${cls})))?`
const BARE_FENCE = '[ \\t]*`{3,}[ \\t]*$'

// [generated entry, hand-written entry, how the body is embedded]
//
// Keep the language include directly inside each container fence. Ownership
// guards belong on the enclosing list, where the marker column is available.
// The column-zero family separately guards against runaway embedded scopes.
const VARIANTS = [
  ['fenced-code-languages', 'code-blocks', `(^|\\G)(?!${BARE_FENCE})`],
  ['fenced-code-languages-on-a-marker-line', 'code-fence-on-marker-line', null],
  ['fenced-code-languages-at-a-body-column', 'code-fence-at-body-column', null],
  ['fenced-code-languages-at-an-indent', 'code-block-at-an-indent', `(^|\\G)(?!${BARE_FENCE})`],
  // The body also ends at a column-0 line, which the outer end cannot see past an open embedded region.
  ['fenced-code-languages-on-a-description-marker-line', 'description-body-fence-at-column-zero', `(^|\\G)(?!${BARE_FENCE})(?=[ \\t]|$)`],
  ['fenced-code-languages-on-a-quote-marker-line', 'code-fence-on-quote-marker-line', null],
]

function narrowLanguage(begin, words) {
  const cls = LANGUAGE_CLASSES.find((c) => begin.split(LANGUAGE_PART(c)).length === 2)
  if (!cls) {
    throw new Error(`generic fence rule no longer has exactly one language capture: ${begin}`)
  }
  return begin.replace(LANGUAGE_PART(cls), `(?: ?((?i:${words.join('|')}))(?!${cls}))`)
}

// The IDE does not unwind all nested scopes on a failed while guard. Keep
// only lines with unclosed groups out of the foreign grammar. Quoted data,
// comments and balanced subexpressions do not affect delimiter accounting.
const triple = String.raw`"{3}(?:[^"\\]++|\\.|"(?!""))*+"{3}|'{3}(?:[^'\\]++|\\.|'(?!''))*+'{3}`
const quoted = String.raw`(?!""")"(?:[^"\\]++|\\.)*+"|(?!''')'(?:[^'\\]++|\\.)*+'|\x60(?:[^\x60\\]++|\\.)*+\x60`
const comment = String.raw`/\*(?:[^*]++|\*(?!/))*+\*/|//.*$`
const atom = String.raw`(?:${triple}|${quoted}|${comment}|[^"'\x60/(){}\[\]]++|/(?![*/]))`
const group = String.raw`(?<group>\((?:${atom}|\g<group>)*+\)|\[(?:${atom}|\g<group>)*+\]|\{(?:${atom}|\g<group>)*+\})`
const multilineOpener = String.raw`^(?:${atom}|${group}|[)}\]])*+(?:[({\[]|/\*|\x60|"{3}|'{3}).*$`

function cssPatterns(key, include) {
  const guard = key === 'fenced-code-languages-at-a-body-column' ? {} : {
    while: key === 'fenced-code-languages-at-an-indent'
      ? `^(?!${BARE_FENCE})` : `^(?!${BARE_FENCE})(?=[ \\t]|$)`,
  }
  return [
    { ...guard, name: 'comment.block.css', begin: String.raw`^[ \t]*/\*(?!.*\*/)`, end: String.raw`\*/|^(?=${BARE_FENCE})` },
    {
      ...guard, begin: String.raw`^([^{}]*)(\{)[ \t]*$`, end: String.raw`\}|^(?=${BARE_FENCE})`,
      beginCaptures: {
        1: { patterns: [{ include: 'source.css#selector-innards' }] },
        2: { name: 'punctuation.section.property-list.begin.bracket.curly.css' },
      },
      contentName: 'meta.property-list.css', patterns: [{ include: 'source.css#rule-list-innards' }],
    },
    ...include,
  ]
}

// Retokenizing an incomplete class or function opens native scopes that
// outlive the fence. Give block declarations bounded captures and send
// only complete expressions before an opening call to the native grammar.
function javascriptPrefixes(tokens) {
  return [
    {
      match: String.raw`^[ \t]*(?:(?:export|default|abstract) +)*(class|interface) +([\w$]+)[^{\n]*\{[ \t]*$`,
      captures: { 1: { name: 'storage.type.class.js' }, 2: { name: 'entity.name.type.class.js' } },
    }, {
      match: String.raw`^([ \t]*(?:export +)?(?:const|let|var) +[\w$]+)\s*=\s*(?:async +)?(?:\([^()]*\)|[\w$]+)\s*(=>)\s*\{[ \t]*$`,
      captures: { 1: tokens, 2: { name: 'storage.type.function.arrow.js' } },
    }, {
      match: String.raw`^([ \t]*(?:(?:export +)?(?:const|let|var) +[\w$]+\s*=\s*)?(?:await +)?[\w$]+(?:\.[\w$]+)*)\([ \t]*$`,
      captures: { 1: tokens },
    },
  ]
}

function javascriptPatterns(id, scopes, key, opener, include) {
  const tokens = { patterns: scopes.map((scope) => ({ include: scope })) }
  include[0] = { match: opener.replaceAll(comment,
    String.raw`${comment}|/(?![*/])(?:\\.|[^/\\\n])++/[dgimsuvy]*`) }
  include.unshift(...javascriptPrefixes(tokens))
  include.unshift({ match: String.raw`^(?!.*//).*?(?:=|=>|(?:[&|?:]|(?<!\+)\+|(?<!-)\-))[ \t]*$` })
  include.unshift({
    match: String.raw`^(?=(?<prefix>[ \t]*(?:export +)?(?:const|let|var)\b[^({\[\n=]+)=[ \t]*[\[{])${opener}`,
    captures: { 1: tokens },
  }, {
    match: String.raw`^([ \t]*(?:export +)?(?:const|let|var)\b[^({\[\n]+),[ \t]*(//.*)?$`,
    captures: { 1: tokens, 2: { name: 'comment.line.double-slash.js' } },
  }, {
    match: String.raw`^[ \t]*(?:(?:export|async) +)*(function)\s*\*?\s*([\w$]*)\s*\([^{}]*\)\s*\{[ \t]*$`,
    captures: { 1: { name: 'storage.type.function.js' }, 2: { name: 'entity.name.function.js' } },
  }, {
    match: String.raw`^([ \t]*(?:if|for|while|switch)\b[^{}]*\))\s*\{[ \t]*$`,
    captures: { 1: tokens },
  }, {
    begin: String.raw`^((?:${quoted}|/(?![*/])|[^"'/\x60\n]++)*+)(/\*)(?!.*\*/)`,
    beginCaptures: { 1: tokens, 2: { name: 'comment.block.js' } }, end: String.raw`\*/|^(?=${BARE_FENCE})`,
    ...(key === 'fenced-code-languages-at-a-body-column' ? {} : {
      while: key === 'fenced-code-languages-at-an-indent'
        ? `^(?!${BARE_FENCE})` : `^(?!${BARE_FENCE})(?=[ \t]|$)`,
    }),
    contentName: 'comment.block.js',
  })
  if (id === 'typescript' || id === 'typescriptreact') {
    include.unshift({
      match: String.raw`^[ \t]*(?:export +)?(let|var|const) +([\w$]+)\s*(:)\s*([^;=\n]+)$`,
      captures: {
        1: { name: 'storage.type.ts' }, 2: { name: 'variable.other.readwrite.ts' },
        3: { name: 'punctuation.separator.type.annotation.ts' }, 4: { name: 'meta.type.annotation.ts' },
      },
    })
  }
  return include
}

function documentPatterns(id, key, include) {
  // Block-oriented grammars keep a document or collection open even on
  // plain text. Embed their inline rules without the document wrapper.
  if (id === 'css' || id === 'scss') return cssPatterns(key, include)
  if (id === 'markdown') return [{ include: 'text.html.markdown#inline' }]
  if (id === 'yaml') return [
    { match: String.raw`^([ \t]*)([^:#\n]+)(:)(?= |$)`, captures: {
      2: { name: 'entity.name.tag.yaml' }, 3: { name: 'punctuation.separator.key-value.mapping.yaml' },
    } },
    { include: 'source.yaml#comment' }, { include: 'source.yaml#flow-scalar-plain-out-implicit-type' },
  ]
  if (id === 'json') return [
    { match: String.raw`"(?:[^"\\\n]++|\\.)*+"(?=\s*:)`, name: 'support.type.property-name.json' },
    { match: String.raw`[{}\[\]]`, name: 'punctuation.definition.structure.json' },
    ...include,
  ]
}

function carvePatterns(include, key) {
  // A zero-width opener restores the line anchor when the inner region ends.
  // The guard then prevents reopening on the same bare fence, leaving the
  // outer rule to check its width. A paragraph in the embedded
  // document must not take a line outside the surrounding definition.
  include.splice(0, include.length,
    { begin: String.raw`^[ \t]*(%{3,}).*$`, name: 'comment.block.carve',
      end: String.raw`^[ \t]*\1(?!%)[ \t]*$|^(?=${BARE_FENCE})` +
        (key === 'fenced-code-languages-on-a-description-marker-line' ? '|^(?=\\S)' : '') },
    { begin: String.raw`^(?!\G)(?=[ \t]*\x60{3,}[^\x60\n]*$)`,
      end: String.raw`^(?!\G)(?=${BARE_FENCE})` +
        (key === 'fenced-code-languages-on-a-description-marker-line' ? '|^(?=\\S)' : ''),
      name: 'markup.raw.block.fenced.code.carve' },
    { include: '#divs' }, { include: '#headings' }, { include: '#tables' }, { include: '#block-quotes' },
    { match: String.raw`^[ \t]*([-*]) +((?<=[-*] )\[[ xX\-_>/!?]\] +)?`, name: 'markup.list.unnumbered.carve',
      captures: { 1: { name: 'keyword.control.list.begin.carve' }, 2: { name: 'keyword.control.task-list.carve' } } },
    { begin: String.raw`^([ \t]*)(::) +(?=\S)`, end: String.raw`^(?!\1::? )`,
      beginCaptures: { 2: { name: 'markup.list.definition.term.carve keyword.control.list.begin.carve' } },
      patterns: [
        { match: String.raw`^[ \t]*(:) +`, name: 'markup.list.definition.carve',
          captures: { 1: { name: 'keyword.control.list.begin.carve' } } },
        { include: '#heading-glued-host' },
        { include: '#heading-inline' },
      ] },
    { match: String.raw`^[ \t]*((?:[0-9]+|[a-zA-Z]|[ivxlcdm]+|[IVXLCDM]+)[.)]|\.) +`,
      name: 'markup.list.numbered.carve', captures: { 1: { name: 'keyword.control.list.begin.carve' } } },
    { match: String.raw`^[ \t]*%%.*$`, name: 'comment.line.percent.carve' },
    { include: '#heading-glued-host' }, { include: '#heading-inline' })
}

function embeddedPatterns(id, scopes, key) {
  const container = key === 'fenced-code-languages-on-a-description-marker-line' ||
    key === 'fenced-code-languages-at-a-body-column' || key === 'fenced-code-languages-on-a-marker-line'
  const records = id === 'csv' || id === 'tsv'
  const include = scopes.map((scope) => ({ include: container && records ? scope + '#container' : scope }))
  // IntelliJ drops only a single pair of scopes on a failed while guard.
  // Reserve lines with multiline openers for the parent fence rather than
  // creating an embedded region whose end can outlive its owner.
  if (!records && id !== 'carve' && (key === 'fenced-code-languages-at-an-indent' ||
    key === 'fenced-code-languages-on-a-description-marker-line' || key === 'fenced-code-languages-at-a-body-column')) {
    const document = documentPatterns(id, key, include)
    if (document) return document
    const python = id === 'python'
    const opener = python
      ? multilineOpener.replaceAll(comment, '#.*$').replaceAll('/(?![*/])', '/').replaceAll('/(){}', '/#(){}')
      : multilineOpener
    include.unshift({ match: opener })
    if (id === 'java') include.unshift({
      match: String.raw`^[ \t]*((?:(?:public|protected|private|abstract|static|final|sealed) +)*)(class|interface|enum|record) +([\w$]+)[^{\n]*\{[ \t]*$`,
      captures: {
        1: { name: 'storage.modifier.java' }, 2: { name: 'storage.modifier.java' },
        3: { name: 'entity.name.type.class.java' },
      },
    })
    if (python) {
      const guard = key === 'fenced-code-languages-at-a-body-column' ? {} : {
        while: key === 'fenced-code-languages-at-an-indent'
          ? `^(?!${BARE_FENCE})` : `^(?!${BARE_FENCE})(?=[ \\t]|$)`,
      }
      include.unshift({
        ...guard, begin: String.raw`^([^"'#\n]*?)("{3}|'{3})(?!.*\2)`,
        beginCaptures: { 2: { name: 'string.quoted.multi.python' } },
        end: String.raw`\2|^(?=${BARE_FENCE})`, contentName: 'string.quoted.multi.python',
      })
    }
    if (['javascript', 'typescript', 'javascriptreact', 'typescriptreact'].includes(id)) {
      return javascriptPatterns(id, scopes, key, opener, include)
    }
    if (['java', 'c', 'cpp', 'csharp', 'go', 'kotlin', 'rust', 'swift', 'scala', 'php'].includes(id)) {
      include.unshift({
        begin: String.raw`^[ \t]*/\*(?!.*\*/)`, end: String.raw`\*/|^(?=${BARE_FENCE})`,
        ...(key === 'fenced-code-languages-at-a-body-column' ? {} : {
          while: key === 'fenced-code-languages-at-an-indent'
            ? `^(?!${BARE_FENCE})` : `^(?!${BARE_FENCE})(?=[ \\t]|$)`,
        }),
        name: `comment.block.${id}`,
      })
    }
    if (scopes.some((scope) => /^text\.(?:html|xml)/.test(scope))) {
      include.unshift({ match: String.raw`^.*(?:<!--(?!.*-->)|<(?i:script|style|textarea|title)\b(?!.*</(?i:script|style|textarea|title)\s*>)|<[/!?a-zA-Z][^>]*$).*$` })
    }
  }
  return include
}

function languageRule(generic, [id, words, scopes], whileGuard, key) {
  const { comment, ...rule } = generic
  rule.begin = narrowLanguage(generic.begin, words)
  const include = embeddedPatterns(id, scopes, key)
  const embedded = `meta.embedded.block.${id}`
  // A Carve body may hold fences of its own, so it always takes the outer rule's
  // exact-width closer rather than a guard that stops at the first bare fence.
  if (id === 'carve' && !['fenced-code-languages', 'fenced-code-languages-on-a-quote-marker-line'].includes(key)) {
    carvePatterns(include, key)
  }
  if (!whileGuard || id === 'carve') {
    // A scope name may carry several scopes, which is how the body keeps the raw
    // scope the generic rule gives it AND gains the embedded one.
    const contentName = rule.contentName ? `${rule.contentName} ${embedded}` : embedded
    // The generic rule's own patterns come first: a quoted body line's `> ` belongs to the quote.
    return { ...rule, contentName, patterns: [...(generic.patterns ?? []), ...include] }
  }
  // The outer end resolves the opener width. A shorter bare fence may
  // reset a foreign grammar, but the body stays in its embedded scope.
  if (key === 'fenced-code-languages-at-an-indent' || key === 'fenced-code-languages-on-a-description-marker-line') {
    const contentName = rule.contentName ? `${rule.contentName} ${embedded}` : embedded
    const records = id === 'csv' || id === 'tsv'
    const boundary = records ? whileGuard.replace(`(?!${BARE_FENCE})`, '') : whileGuard
    const guard = { begin: '\\G', while: boundary, patterns: include }
    if (records) guard.end = `^(?=${BARE_FENCE})`
    return { ...rule, contentName, patterns: [guard] }
  }
  // The bundled record grammars close their own nested scopes at a bare fence.
  // Let those ends run before popping the embedding or the IDE retains parent scopes.
  if (id === 'csv' || id === 'tsv') {
    const boundary = whileGuard.replace(`(?!${BARE_FENCE})`, '')
    const end = `^(?=${BARE_FENCE})`
    return { ...rule, patterns: [{ begin: '\\G', while: boundary, end, contentName: embedded, patterns: include }] }
  }
  // Measured: the IDE's TextMate engine honors `while` and resolves an include into
  // another registered grammar in the same syntax table (CarveFenceEmbedTest).
  return {
    ...rule,
    patterns: [{ begin: '\\G', while: whileGuard, contentName: embedded, patterns: include }],
  }
}

const ownerEnd = String.raw`^\G(?=[ \t]*\S)|`

function definitionFence(rule) {
  const result = { ...rule, end: ownerEnd + rule.end }
  if (rule.patterns) result.patterns = rule.patterns.map((pattern) => {
    if (pattern.include?.endsWith('#container')) return { include: pattern.include.replace('#container', '#definition') }
    if (!pattern.end) return pattern
    // Include the newline so closing the inner rule retains the owner's
    // anchor, instead of restoring the opener's byte offset.
    const begin = pattern.contentName === 'comment.block.js'
      ? pattern.begin + String.raw`(.*\n?)` : pattern.begin + String.raw`(.*)\n?`
    const nested = { ...pattern, begin, end: ownerEnd + pattern.end }
    if (pattern.contentName === 'comment.block.js') {
      nested.beginCaptures = { ...pattern.beginCaptures, 3: { name: pattern.contentName } }
    }
    return nested
  })
  return result
}

export function generate(grammar, langs = languages()) {
  const entries = {}
  for (const [key, source, whileGuard] of VARIANTS) {
    const generic = grammar.repository[source].patterns.filter((rule) => rule.begin)[0]
    entries[key] = { patterns: langs.map((language) => languageRule(generic, language, whileGuard, key)) }
  }
  // The definition guard anchors an owned record beyond column zero.
  // A zero anchor instead lets every quoted field, record and the fence
  // itself end before the peer marker, without consulting field whitespace.
  const owner = 'description-body-fence-at-a-body-column'
  const body = entries['fenced-code-languages-at-a-body-column'].patterns
  const generic = grammar.repository['code-fence-at-body-column'].patterns.find((rule) => rule.begin)
  const patterns = [...body, generic].map(definitionFence)
  const rest = grammar.repository[owner].patterns.filter((rule) =>
    !rule.contentName?.includes('meta.embedded.block.') &&
    rule.include !== '#code-fence-at-body-column' && rule.name !== generic.name)
  entries[owner] = { patterns: [...patterns, ...rest] }
  return entries
}

// Returns [start, end) of the JSON value that follows `"key":` at `depth` 2
// (a repository entry), skipping over strings so braces inside regexes do not count.
function valueSpan(text, key) {
  const needle = `"${key}": `
  let depth = 0
  for (let i = 0; i < text.length; i++) {
    const ch = text[i]
    if (ch === '"') {
      if (depth === 2 && text.startsWith(needle, i)) {
        const start = i + needle.length
        return [start, skipValue(text, start)]
      }
      i = skipString(text, i)
    } else if (ch === '{' || ch === '[') depth++
    else if (ch === '}' || ch === ']') depth--
  }
  return null
}

function skipString(text, i) {
  for (i++; text[i] !== '"'; i++) if (text[i] === '\\') i++
  return i
}

function skipValue(text, i) {
  let depth = 0
  for (; i < text.length; i++) {
    const ch = text[i]
    if (ch === '"') i = skipString(text, i)
    else if (ch === '{' || ch === '[') depth++
    else if (ch === '}' || ch === ']') {
      depth--
      if (depth === 0) return i + 1
    }
  }
  throw new Error('unterminated JSON value')
}

// One rule per line keeps a language's three variants reviewable as one-line diffs.
const indentValue = (value) =>
  `{\n      "patterns": [\n${value.patterns.map((rule) => `        ${JSON.stringify(rule)}`).join(',\n')}\n      ]\n    }`

function splice(text, entries) {
  for (const [key, value] of Object.entries(entries)) {
    const span = valueSpan(text, key)
    if (span) {
      const rendered = indentValue(value)
      text = text.slice(0, span[0]) + rendered + text.slice(span[1])
    } else {
      const anchor = valueSpan(text, 'code-fence-at-body-column')
      text = `${text.slice(0, anchor[1])},\n    "${key}": ${indentValue(value)}${text.slice(anchor[1])}`
    }
  }
  return text
}

// Each complete tab stop may be spelled with spaces or a tab independently
// on each line. Only the residual spaces must be captured literally.
// Leading tabs reach the next stop. The marker itself uses spaces.
function markerWidth(width) {
  const stop = String.raw`(?: {0,3}\t|[^\t\n]{4})`
  return String.raw`^(?=${stop}{${Math.floor(width / 4)}}[^\t\n]{${width % 4}}:: )`
}

function termColumns(text, grammar) {
  const [wrapper, plain, bullet] = grammar.repository.lists.patterns
  const markers = grammar.repository.lists.patterns.find((rule) => rule.beginCaptures?.[8] && !rule.while)
  const patterns = []
  for (let depth = 1; depth <= 99; depth++) {
    const stops = String.raw`(?: {4}| {0,3}\t){${depth}}`
    const column = stops + '\\1'
    patterns.push({
      ...plain,
      patterns: plain.patterns.map((rule) => rule.beginCaptures && !rule.beginCaptures[4] ? {
        ...rule, begin: rule.begin.replace('([ \\t]+)', stops + '( {0,3})'),
        end: rule.end.replace('\\1', column), while: rule.while.replace('\\1', column),
      } : rule),
      begin: plain.begin.replace('([ \\t]+)', stops + '( {0,3})'),
      end: plain.end.replace('\\1', column), while: plain.while.replace('\\1', column),
    })
    if (depth >= 4) {
      const indent = String.raw`(?: {4}| {0,3}\t){${Math.floor(depth / 4)}}` + ' '.repeat(depth % 4)
      patterns.push({
        ...plain,
        patterns: plain.patterns.map((rule) => rule.beginCaptures && !rule.beginCaptures[4] ? {
          ...rule, begin: rule.begin.replace('([ \\t]+)', '(' + indent + ')'),
          end: rule.end.replace('\\1', indent), while: rule.while.replace('\\1', indent),
        } : rule),
        begin: markers.begin.replace('^', markerWidth(depth)),
        beginCaptures: markers.beginCaptures,
        end: plain.end.replace('\\1', indent), while: plain.while.replace('\\1', indent),
      })
    }
    if (depth >= 5) {
      patterns.push(chainTerm(plain, bullet, depth, false), chainTerm(plain, bullet, depth, true))
    }
  }
  const pos = text.indexOf('"comment": "Generated term columns"')
  if (pos < 0) throw new Error('missing term column template')
  const start = text.lastIndexOf('{', pos)
  const { patterns: ignored, ...guard } = wrapper
  const header = JSON.stringify(guard, null, 2).replaceAll('\n', '\n        ').slice(0, -2)
  const lines = patterns.map((rule) => JSON.stringify(rule)).join(',\n            ')
  return text.slice(0, start) + header + ',\n          "patterns": [\n            ' +
    lines + '\n          ]\n        }' + text.slice(skipValue(text, start))
}

// Like chainBoundary, keep each separator so wider gaps count toward the owner.
function chainTerm(plain, bullet, depth, task) {
  const prefix = '([-*])( ++)' + '[-*]( ++)'.repeat(depth - 1)
  const checkbox = task ? String.raw`((?<=[-*] )\[[ xX\-_>/!?]\])( ++)` : ''
  const term = depth + 4 + 2 * Number(task)
  let column = '\\1'
  for (let i = 4; i < depth + 4; i++) column += ` \\${i}`
  if (task) column += `   \\${depth + 5}`
  return {
    ...plain,
    begin: String.raw`^([ \t]*)(${prefix}${checkbox})((::) +)(?=[ \t]*\S)`,
    beginCaptures: {
      2: bullet.beginCaptures[2], 3: bullet.beginCaptures[3],
      ...(task ? { [term - 2]: { name: 'keyword.control.task-list.carve' } } : {}),
      [term]: plain.beginCaptures[2], [term + 1]: plain.beginCaptures[3],
    },
    end: plain.end.replace('\\1', column), while: plain.while.replace('\\1', column),
  }
}

// Each bullet opens a list and an item. Emit one transparent region per
// possible parent up to carve-js MAX_DEPTH (200). Repeating one capture
// would keep only the last gap, losing intermediate owners on a dedent.
// The first separator space stands in for its bullet in the line guard.
function chainBoundary(text, grammar) {
  const rules = grammar.repository.lists.patterns
  const wrapper = rules.find((rule) => rule.patterns?.[0]?.comment === 'Generated chain boundary')
  const template = wrapper.patterns[0]
  const item = rules.find((rule) => rule.beginCaptures?.[0]?.name === 'markup.list.unnumbered.carve' && rule.beginCaptures?.[6]?.name === 'keyword.control.task-list.carve')
  const [fence, markers] = template.patterns.filter((rule) => rule.comment !== 'Nested item')
  const body = [fence, markers, ...item.patterns.slice(1)]
  const lazy = item.end.split(String.raw`(?!\1(?:\2[ \t]| {0,3}\t))(?!`)[1].slice(0, -1)
  let child
  for (let depth = 99; depth > 0; depth--) {
    const prefix = '[-*]( )( *+)'.repeat(depth)
    let indent = '\\1'
    for (let i = 0; i < depth; i++) {
      indent += `\\${2 * i + 2}\\${2 * i + 2}\\${2 * i + 3}`
    }
    child = {
      comment: depth === 1 ? template.comment : 'Nested item',
      begin: `^(?=([ \\t]*)${prefix}[-*] ++\\S)`,
      while: `\\G(?!^)|^(?=[ \\t]*$|${indent}[ \\t]|${lazy})`,
      patterns: child ? [child, ...body] : body,
    }
  }
  const pos = text.indexOf('"comment": "Generated chain boundary"')
  const start = pos < 0 ? text.indexOf('{"comment":"Generated chain boundary"') : text.lastIndexOf('{', pos)
  if (start < 0) throw new Error('missing chain boundary')
  const output = JSON.stringify(child)
    .replaceAll('{"comment":"Nested item"', '\n              {"comment":"Nested item"')
    .replaceAll(']},{"begin":"^(?=[ ', ']},\n              {"begin":"^(?=[ ')
  return text.slice(0, start) + output + text.slice(skipValue(text, start))
}

// The quote marker count is fixed, but each gap on the next line is free.
// A zero-width match sets the IntelliJ anchor at the start of a potential
// closer. An extra quote consumes the prefix and leaves the line as code.
function quoteBoundary(text, grammar) {
  const marker = '(?:[ \\t]*+(> ))?+'
  const rules = grammar.repository['block-quotes'].patterns
  const openers = rules.filter((rule) => rule.comment !== 'Generated quote boundary')
  // IntelliJ expands every backreference on every body line. Try short
  // prefixes first so ordinary quotes pay only for a handful of captures.
  const guards = [3, 15, 63, 199].flatMap((extra) => openers.map((opener) => {
    const base = opener.begin.split('(>)')[0] + '(>) '
    const start = Object.hasOwn(opener, 'contentName') ? 8 : 2
    const begin = base + `(?=${marker.repeat(extra)}` + '[ \\t]*+`{3,}[^`\\n]*$)'
    let prefix = '^[ \\t]*+'
    for (let i = start; i < start + extra; i++) prefix += `\\${i}[ \\t]*+`
    prefix += '>(?= |$)'
    const guard = `\\G(?!^)|(?=${prefix}(?![ \\t]++> ))|${prefix}`
    const beginCaptures = { ...opener.beginCaptures }
    if (opener.name) beginCaptures[0] = { name: opener.name }
    return {
      comment: 'Generated quote boundary', begin, beginCaptures, while: guard, end: '$',
      patterns: [
        { include: '#fenced-code-languages-on-a-quote-marker-line' },
        { include: '#code-fence-on-quote-marker-line' },
      ],
    }
  }))
  grammar.repository['block-quotes'].patterns = [...guards, ...openers]
  const [start, end] = valueSpan(text, 'block-quotes')
  const result = JSON.stringify(grammar.repository['block-quotes'], null, 2).replaceAll('\n', '\n    ')
  return text.slice(0, start) + result + text.slice(end)
}

function isMain() {
  return process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)
}

if (isMain()) {
  const check = process.argv.includes('--check')
  const text = readFileSync(grammarPath, 'utf8')
  const grammar = JSON.parse(text)
  const next = quoteBoundary(chainBoundary(termColumns(splice(text, generate(grammar)), grammar), grammar), grammar)
  JSON.parse(next)
  if (check) {
    if (next !== text) {
      console.error(
        'src/main/resources/textmate/carve.tmLanguage.json: generated fence rules are stale; ' +
          'run node tools/generate-fence-languages.mjs',
      )
      process.exit(1)
    }
    process.exit(0)
  }
  writeFileSync(grammarPath, next)
}
