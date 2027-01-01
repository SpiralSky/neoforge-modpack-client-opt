#!/usr/bin/env bash
# Usage: launch-appcds.sh train|use /path/to/java [same JVM and application args...]
set -euo pipefail
mode=${1:?train or use}
java=${2:?Java 21 executable}
shift 2
archive=${APP_CDS_ARCHIVE:-"$PWD/wave.jsa"}
flags=(-XX:+UseG1GC -XX:+UseStringDeduplication -XX:MaxGCPauseMillis=50 -Xshare:auto -Xlog:cds=info)
case "$mode" in
  train)
    [[ ! -e "$archive" && ! -L "$archive" ]] || { echo "Choose a fresh APP_CDS_ARCHIVE" >&2; exit 1; }
    flags+=("-XX:ArchiveClassesAtExit=$archive");;
  use)
    [[ -s "$archive" ]] || { echo "Missing training archive" >&2; exit 1; }
    flags+=("-XX:SharedArchiveFile=$archive");;
  *) exit 2;;
esac
exec "$java" "${flags[@]}" "$@"
