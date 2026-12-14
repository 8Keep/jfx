#!/usr/bin/env bash
# Run from a Linux build tree or from the unpacked test kit. Requires JDK 25+.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
pipeline=${1:-es2}
if (( $# )); then shift; fi
export GDK_BACKEND=wayland
unset DISPLAY
options=(--enable-native-access=javafx.graphics -Dprism.verbose=true)
case "$pipeline" in
    zink)
        export MESA_LOADER_DRIVER_OVERRIDE=zink GALLIUM_DRIVER=zink
        options+=(-Dprism.order=es2 -Dprism.es2.requireZink=true)
        ;;
    es2|sw) options+=("-Dprism.order=$pipeline") ;;
    *) echo "Usage: $0 [es2|zink|sw] [--stress] [--check-size] [--kiosk] [--handoff]" >&2; exit 2 ;;
esac
if [[ -d "$here/lib" ]]; then
    modules="$here/lib"
    native="$modules"
else
    root=$(cd "$here/../../.." && pwd)
    modules="$root/modules/javafx.base/build/classes/java/main"
    modules+=":$root/modules/javafx.graphics/build/classes/java/main"
    modules+=":$root/modules/javafx.controls/build/classes/java/main"
    native=$(find "$root/modules/javafx.graphics/build/libs" -name '*.so' -printf '%h\n' | sort -u | paste -sd:)
fi
if [[ -n "${SMOKE_CAPTURE:-}" ]]; then options+=("-Dsmoke.capture=$SMOKE_CAPTURE"); fi
launch=(java --module-path "$modules" --add-modules javafx.controls "-Djava.library.path=$native" \
    "${options[@]}" "$here/WaylandSmoke.java" "$@")
if [[ -n "${SMOKE_CAPTURE:-}" ]]; then
    # The capture harness checks logs and needs the JVM's PID for timeout cleanup.
    exec "${launch[@]}"
fi
# Quantum can report a paint failure to stderr and continue rendering.
# Require a completed test and check for those failures even on a zero exit.
"${launch[@]}" 2>&1 | awk '
    /^PASSED$/ { passed = 1; next }
    /^[[:alnum:]_.$]+(Exception|Error)(:|$)|Exception in thread|uncaught:/ { failed = 1 }
    { print; fflush() }
    END { if (!passed || failed) exit 1 }
'
echo PASSED
