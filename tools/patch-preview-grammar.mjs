import { readFileSync, writeFileSync } from 'node:fs'

// In 0.2.5 an even run of backslashes also counts as escaping '<'. Use the
// grammar's escaped-hyphen boundary until the upstream grammar does so.
const path = process.argv[2]
const source = readFileSync(path, 'utf8')
const before = String.raw`(?<=\\<))(?!-{2,}>)`
const after = String.raw`(?<=(?<!\\)(?:\\\\){0,32}\\<))(?!-{2,}>)`
if (source.split(before).length !== 2) throw new Error('Review the escaped arrow boundary in carve-grammars')
const guard = String.raw`(?!(?<=\\)<-{2,})`
const guarded = String.raw`(?!(?<=(?<!\\)(?:\\\\){0,32}\\)<-{2,})`
if (source.split(guard).length !== 2) throw new Error('Review the operator guard in carve-grammars')
writeFileSync(path, source.replace(before, after).replace(guard, guarded))
