#!/bin/bash
# Start from a fresh private scratch directory with only the reference mods and assets link.
set -euo pipefail
S=/tmp/iliekguns67-scratch
P=$HOME/.local/share/PrismLauncher
M=$P/instances/iliekguns67/minecraft
[[ -d $S && ! -L $S && -O $S && -d $S/mods && ! -L $S/mods ]]
[[ $(realpath "$S/mods") == "$S/mods" && ! -e $S/mods/iliekguns67-client-opt-0.1.0.jar ]]
[[ $(realpath "$S/assets") == "$P/assets" ]]
[[ -z $(find "$S/mods" -type l -print -quit) ]]
diff -qr "$M/mods" "$S/mods"
export JAVA_HOME=$P/java/java-runtime-delta
./gradlew build --offline --no-daemon --max-workers=2
python3 tools/check-jar.py
cp tools/launch.py "$S/"
bash tools/pair.sh control
cp -n build/libs/iliekguns67-client-opt-0.1.0.jar "$S/mods/"
bash tools/pair.sh treatment
repo=$PWD
cd "$S"
tags=(control-cold control-warm treatment-cold treatment-warm)
python3 "$repo/tools/report.py" "${tags[@]}"
"$JAVA_HOME/bin/java" "$repo/tools/Census.java" "${tags[@]}"
