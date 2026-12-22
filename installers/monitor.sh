#!/bin/sh
set -eu
cd "$(dirname "$0")"
PATH="$PATH:/opt/homebrew/bin:/usr/local/bin:$HOME/.docker/bin:/Applications/Docker.app/Contents/Resources/bin"
export PATH
case "$(uname -s)" in
  Darwin) data="$HOME/Library/Application Support/PortKit/Data"; java=runtime/Contents/Home/bin/java ;;
  Linux) data="$HOME/.local/share/PortKit/Data"; java=runtime/bin/java ;;
esac
if ! docker compose version >/dev/null 2>&1 || [ "$(docker version --format '{{.Server.Os}}' 2>/dev/null)" != linux ]; then
  msg="Start Docker with Linux containers and Docker Compose v2, then reopen PortKit Monitor."
  echo "$msg" >&2
  if [ "${1:-}" != --no-browser ]; then
    if [ "$(uname -s)" = Darwin ]; then
      /usr/bin/osascript -e 'display alert "PortKit Monitor" message "Start Docker Desktop with Compose v2, then reopen PortKit Monitor."'
    elif command -v notify-send >/dev/null; then
      notify-send 'PortKit Monitor' "$msg"
    fi
  fi
  exit 1
fi
trap '' HUP
exec "$java" "-Dportkit.data=$data" -jar target/monitor-1.0.jar --launch "$@"
