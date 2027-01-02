// Entry of src/main/resources/js/carve.iife.js, bundled by tools/build-carve-bundle.sh
// from inside a carve-js checkout, so the public and internal modules share one source graph. The global
// `carve` holds the 0.2 root API and the standard extensions, the Markdown, plain
// text and ANSI exports and the importers under their own names.
export * from './public/index.ts'
// The editor's explicit flatten action remains an engine helper outside the public root API.
export { flatten } from './src/flatten.ts'
export * as extensions from './public/extensions.ts'
export * as exporters from './public/export.ts'
export * as importers from './import/src/index.ts'
import { renderWithDocumentTransforms } from './public/index.ts'

// The preview render: the document transforms of the extension set (C2-X-053) run first.
export function renderPreview(document, options) {
  const { transforms = [], ...rest } = options
  return renderWithDocumentTransforms(document, transforms, rest).html
}

const BARE_URL = /https?:\/\/[^\s<>]+/g
const TRAILING_PUNCTUATION = '.,;:!?\'")]'
const OFF_SITE = /^https?:\/\//i
const NO_AUTOLINK = new Set(['link', 'image', 'code', 'code_block', 'raw_block', 'raw_inline', 'math'])

const OPENER = { ')': '(', ']': '[' }

// Drops the punctuation of the sentence after an address, but keeps a ")" or "]" that closes a bracket inside it.
export function trimAddress(address) {
  let end = address.length
  const unmatched = {}
  while (end > 0 && TRAILING_PUNCTUATION.includes(address[end - 1])) {
    const closer = address[end - 1]
    if (OPENER[closer]) {
      unmatched[closer] ??= address.split(closer).length - address.split(OPENER[closer]).length
      if (unmatched[closer]-- <= 0) break
    }
    end--
  }
  return address.slice(0, end)
}

const openBrackets = (text) => text.split(/[([]/).length - text.split(/[)\]]/).length

// The part of the text that no space or angle bracket separates from its end.
function lastRun(text) {
  let start = text.length
  while (start > 0 && !/[\s<>]/.test(text[start - 1])) start--
  return text.slice(start)
}

// The parser reads the "#name" in "https://example.org/#name" as a tag. This joins such a tag with the text around
// it, unless a closing bracket without its opening one has ended the address.
export function joinFragments(children) {
  const joined = []
  // The brackets that the address at the end of the last text leaves open, null without an address.
  let open = null
  let afterTag = false
  children.forEach((child, index) => {
    const isTag = child.type === 'tag' && open !== null && open >= 0
    const isRest = child.type === 'text' && afterTag
    if (isTag || isRest) {
      const last = joined.pop()
      joined.push({ ...last, value: last.value + (isTag ? '#' + child.name : child.value) })
    } else {
      joined.push(child)
    }
    afterTag = isTag
    if (isTag) return
    const beforeTag = child.type === 'text' && children[index + 1]?.type === 'tag'
    const run = beforeTag ? lastRun(child.value) : ''
    const start = run.search(/https?:\/\/[^.,;:!?'")\]]/)
    if (isRest && beforeTag && run === child.value) open += openBrackets(run)
    else open = start < 0 ? null : openBrackets(run.slice(start))
  })
  return joined
}

function autolinked(node) {
  const value = node.value || ''
  const pieces = []
  let at = 0
  for (const match of value.matchAll(BARE_URL)) {
    const url = trimAddress(match[0])
    if (!/^https?:\/\/./.test(url)) continue
    if (match.index > at) pieces.push({ type: 'text', value: value.slice(at, match.index) })
    pieces.push({ type: 'link', href: url, children: [{ type: 'text', value: url }] })
    at = match.index + url.length
  }
  if (pieces.length === 0) return [node]
  if (at < value.length) pieces.push({ type: 'text', value: value.slice(at) })
  return pieces
}

// The 0.1 autolink and externalLinks extensions, rebuilt as a transform of the
// parsed tree: a bare http(s) URL in prose becomes a link, and an off-site link
// opens in a new browsing context with rel="noopener noreferrer".
export function decorateLinks(document) {
  const walk = (node, linkable) => {
    if (node.type === 'link' && node.href && OFF_SITE.test(node.href)) {
      const pairs = (node.attrs && node.attrs.keyValues) || []
      const has = (key) => pairs.some((pair) => pair[0] === key)
      const added = []
      if (!has('target')) added.push(['target', '_blank'])
      if (!has('rel')) added.push(['rel', 'noopener noreferrer'])
      if (added.length) node.attrs = Object.assign({}, node.attrs, { keyValues: pairs.concat(added) })
    }
    const childLinkable = linkable && !NO_AUTOLINK.has(node.type)
    for (const key of Object.keys(node)) {
      const value = node[key]
      if (key === 'pos' || key === 'attrs' || !Array.isArray(value)) continue
      if (!value.some((child) => child && typeof child === 'object' && typeof child.type === 'string')) continue
      if (childLinkable) node[key] = joinFragments(value).flatMap((child) => (child.type === 'text' ? autolinked(child) : [child]))
      for (const child of node[key]) walk(child, childLinkable)
    }
  }
  walk(document, true)
  return document
}
