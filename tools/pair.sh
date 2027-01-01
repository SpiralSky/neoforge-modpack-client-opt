#!/bin/bash
set -eu
S=/tmp/iliekguns67-scratch
[[ ${PREPARED:-} ]] || bash tools/fresh.sh "$1"
for tag in "$1"-cold "$1"-warm; do
  bash tools/run.sh "$tag" > "$S/$tag.scope" 2>&1
  grep -q "PROBE end " "$S/$tag.out"
  mv -T "$S/saves/WaveTwo" "$S/$tag.world"
  cp "$S/logs/latest.log" "$S/$tag.log"
  if [[ -f $S/logs/iliekguns67-opt-profile.json ]]; then cp "$S/logs/iliekguns67-opt-profile.json" "$S/$tag.json"; fi
  grep 'Game took .*seconds to start' "$S/$tag.log"
  grep "^$tag " "$S/$tag.scope"
done
