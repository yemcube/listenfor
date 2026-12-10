#!/usr/bin/env bash
# ./gradlew with the shared-machine limits, from whichever worktree this script sits in.
#
#   gradle.sh assembleDebug testDebugUnitTest
set -euo pipefail
here=$(dirname "$(readlink -f "$0")")
. "$here/env.sh"
cd "$here/../.."
exec ./gradlew -Dorg.gradle.jvmargs="-Xmx2g -Dfile.encoding=UTF-8" \
  -Pkotlin.daemon.jvmargs=-Xmx1536m --max-workers=4 "$@"
