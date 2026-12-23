#!/usr/bin/env bash
# The vendored fence-language table is a copy. Prove it still is.
#
# tools/fence-languages.json is carve-grammars' table, vendored so this grammar
# embeds the same fence languages as every other Carve editor grammar.
set -euo pipefail

here="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
local_file="$here/fence-languages.json"
upstream="${CARVE_GRAMMARS_DIR:-}"

if [[ -z "$upstream" ]]; then
  work="$(mktemp -d)"
  trap 'rm -rf "$work"' EXIT
  git clone --quiet --depth 1 --branch main https://github.com/markup-carve/carve-grammars "$work/cg"
  upstream="$work/cg"
fi

remote_file="$upstream/fence-languages/fence-languages.json"
if [[ ! -f "$remote_file" ]]; then
  echo "No fence-languages/fence-languages.json in $upstream" >&2
  exit 1
fi

if ! diff -q "$local_file" "$remote_file" >/dev/null; then
  echo "The vendored fence-language table has drifted from carve-grammars:"
  # `diff` exits 1 on a difference, which `pipefail` would turn into an abort
  # before the remediation line.
  diff "$local_file" "$remote_file" | head -40 || true
  echo
  echo "Re-copy tools/fence-languages.json, then run node tools/generate-fence-languages.mjs."
  exit 1
fi
# The csv and tsv grammars are ports: the local copies also close at their fence, so they never equal
# upstream. These are the upstream files they were ported from. Port a change first, then update the hash.
declare -A ported=(
  [csv]=079293d8fba090dee97cffe20fbc7e43741b468229b1376e9f6e576388a59241
  [tsv]=5163cfae5071f2c5c74de83834819b2ab3e688013c39eaa4aec19a8084612510
)
for language in csv tsv; do
  remote_grammar="$upstream/textmate/$language.tmLanguage.json"
  if ! printf '%s  %s\n' "${ported[$language]}" "$remote_grammar" | sha256sum --check --status; then
    echo "carve-grammars changed its $language grammar since it was ported: $remote_grammar" >&2
    exit 1
  fi
done
printf 'check-fence-languages-drift: %s row(s) match carve-grammars.\n' \
  "$(python3 -c "import json,sys; print(len(json.load(open(sys.argv[1], encoding='utf-8'))['languages']))" "$local_file")"
