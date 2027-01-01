#!/bin/bash
set -eu
S=/tmp/iliekguns67-scratch
cd "$S"
[[ $(pwd -P) == "$S" && -O . && -d mods && ! -L mods && -d saves && ! -L saves ]]
[[ $1 =~ ^[a-z0-9-]+$ && -z $(find saves -mindepth 1 -print -quit) ]]
if [[ ! -e wave-seed ]]; then
  mkdir wave-seed
  cp -r config defaultconfigs options.txt resourcepacks tacz wave-seed/
  mv wave-seed/config/iliekguns67-opt.properties wave-seed/old.properties
  sed -i -e 's/^enableVsync:.*/enableVsync:false/' -e 's/^maxFps:.*/maxFps:260/' \
    -e 's/^pauseOnLostFocus:.*/pauseOnLostFocus:false/' -e 's/^renderDistance:.*/renderDistance:8/' \
    -e 's/^simulationDistance:.*/simulationDistance:5/' wave-seed/options.txt
fi
mkdir "prior-$1"
for file in config defaultconfigs options.txt resourcepacks tacz cache .cache .nv .config logs tmp dynamic-resource-pack-cache paxdca_generated patchouli_books patchouli_data.json xaero shaderpacks schematics moonlight-global-datapacks downloads quantified-api.log; do
  if [[ -e $file ]]; then mv "$file" "prior-$1/"; fi
done
mkdir cache logs tmp
cp -r wave-seed/{config,defaultconfigs,options.txt,resourcepacks,tacz} .
