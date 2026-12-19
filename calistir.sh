#!/usr/bin/env sh
set -eu
root=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
if [ ! -f "$root/build/ekipman.jar" ] || [ ! -f "$root/build/gson.jar" ]; then
    if [ ! -x "$root/desktop/build/install/desktop/bin/desktop" ]; then
        sh "$root/gradlew" -p "$root" :desktop:installDist >&2
    fi
    exec "$root/desktop/build/install/desktop/bin/desktop" "$@"
fi
classpath="$root/build/ekipman.jar:$root/build/gson.jar"
case "$(uname -s)" in
    MINGW*|MSYS*|CYGWIN*) classpath=$(cygpath -wp "$classpath") ;;
esac
exec java -Dfile.encoding=UTF-8 -cp "$classpath" lab.MainKt "$@"
