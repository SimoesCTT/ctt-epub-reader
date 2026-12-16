#!/usr/bin/env sh
set -eu
APP_HOME=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
if command -v gradle >/dev/null 2>&1; then
  exec gradle -p "$APP_HOME" "$@"
fi
printf '%s\n' 'Gradle is not installed. Install Gradle 8.10.2 or newer, then run: gradle -p . assembleDebug' >&2
exit 1
