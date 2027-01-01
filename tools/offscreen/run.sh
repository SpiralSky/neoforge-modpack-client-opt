#!/usr/bin/env bash
set -eu
: "${JAVA_HOME:?set JAVA_HOME to a JDK 21}"
base="${PRISM_HOME:-$HOME/.local/share/PrismLauncher}/libraries"
client="$base/net/minecraft/client/1.21.1-20240808.144430/client-1.21.1-20240808.144430"
out="$PWD/build/scratch/egl"
mkdir -p "$out"
export TMPDIR="$out" EGL_PLATFORM=surfaceless LIBGL_ALWAYS_SOFTWARE="${LIBGL_ALWAYS_SOFTWARE:-1}" MESA_SHADER_CACHE_DISABLE=true
unset DISPLAY WAYLAND_DISPLAY
cp="$out:$PWD/build/libs/iliekguns67-client-opt-1.3.0.jar:$client-srg.jar"
for name in lwjgl lwjgl-natives-linux lwjgl-opengl lwjgl-opengl-natives-linux; do
    cp="$cp:$base/org/lwjgl/$name/3.3.3/$name-3.3.3.jar"
done
jni="${JNI_HEADERS:-$JAVA_HOME/include}"
cc -fPIC -shared -I"$jni" -I"$jni/linux" tools/offscreen/context.c -lEGL -o "$out/context.so"
"$JAVA_HOME/bin/javac" -J-XX:-UsePerfData -J-Djava.io.tmpdir="$out" -proc:none -d "$out" -cp "$cp" tools/offscreen/Offscreen.java
for shader in rendertype_entity_cutout rendertype_item_entity_translucent_cull; do
"$JAVA_HOME/bin/java" -XX:-UsePerfData -Djava.io.tmpdir="$out" -Dorg.lwjgl.system.SharedLibraryExtractPath="$out" \
    -cp "$cp" dev.spiral.opt.Offscreen "$out/context.so" "$client-extra.jar" "$shader"
done
