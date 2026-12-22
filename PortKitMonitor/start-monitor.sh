#!/bin/sh
set -eu
cd "$(dirname "$0")"
# Finder and desktop shortcuts can have a minimal PATH.
PATH="$PATH:/opt/homebrew/bin:/usr/local/bin:$HOME/.docker/bin:/Applications/Docker.app/Contents/Resources/bin"
export PATH
trap '' HUP
exec java -jar target/monitor-1.0.jar --launch "$@"
