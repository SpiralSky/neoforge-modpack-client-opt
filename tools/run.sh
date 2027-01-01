#!/bin/bash
set -eu
P=$HOME/.local/share/PrismLauncher
S=/tmp/iliekguns67-scratch
cp tools/launch.py "$S/"
cd "$S"
mkdir "$1.hud"
unset DISPLAY WAYLAND_DISPLAY WAYLAND_SOCKET
export XDG_RUNTIME_DIR=$S/runtime HOME=$S XDG_CACHE_HOME=$S/cache XDG_CONFIG_HOME=$S/.config ALSOFT_DRIVERS=null
exec gamescope --backend headless -r 260 -T "$S/$1.stats" -w 854 -h 480 -- bwrap --ro-bind / / --tmpfs "$P/instances" --bind "$S" "$S" --ro-bind "$P/assets" "$P/assets" --dev-bind /dev /dev --proc /proc --unshare-net -- env GALLIUM_HUD=fps GALLIUM_HUD_VISIBLE=false GALLIUM_HUD_DUMP_DIR="$S/$1.hud" python3 launch.py "$P" "$1"
