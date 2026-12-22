#!/bin/bash
# Run only inside a disposable, isolated container with the release and base mounted read-only.
set -euo pipefail
export HOME="/tmp/Test User" PORTKIT_UPDATE_DIR="/tmp/Test Releases"
mkdir -p "$HOME" "$PORTKIT_UPDATE_DIR"
cd "$HOME"
tar -xzf /installer.tar.gz
sh PortKit/install.sh
export PATH="$HOME/.local/bin:/usr/bin:/bin"
root="$HOME/.local/share/PortKit"
data="$root/Data"
mkdir -p "$data/projects/redis-16379"
echo '["redis:16379"]' > "$data/projects/redis-16379/portkit.json"
cp "$data/projects/redis-16379/portkit.json" expected
trap 'tail -25 "$data/monitor.log"' ERR
request() {
  local response method=GET body=${2:-}
  if [ -n "$body" ]; then method=POST; fi
  exec 3<>/dev/tcp/127.0.0.1/4781 || return 1
  printf '%s /api/%s HTTP/1.1\r\nHost: 127.0.0.1:4781\r\nOrigin: http://127.0.0.1:4781\r\nX-PortKit: monitor\r\nContent-Type: application/json\r\nContent-Length: %s\r\nConnection: close\r\n\r\n%s' "$method" "$1" "${#body}" "$body" >&3
  response=$(cat <&3)
  exec 3>&-
  echo "$response"
}
launch() {
  (cd "$root/App" && runtime/bin/java "-Dportkit.data=$data" -jar target/monitor-1.0.jar --launch --no-browser)
}
upload() {
  exec 3<>/dev/tcp/127.0.0.1/4781
  printf 'POST /api/updates/upload HTTP/1.1\r\nHost: 127.0.0.1:4781\r\nOrigin: http://127.0.0.1:4781\r\nX-PortKit: monitor\r\nContent-Type: application/octet-stream\r\nContent-Length: %s\r\nConnection: close\r\n\r\n' "$(stat -c %s "$1")" >&3
  cat "$1" >&3
  cat <&3
  exec 3>&-
}
launch
request updates | grep '"available":null'
cp /feature.portkit "$PORTKIT_UPDATE_DIR/PortKit-1.2.3.portkit"
request updates | grep '"version":"1.2.3"'
mv "$PORTKIT_UPDATE_DIR/PortKit-1.2.3.portkit" "$HOME/download.portkit"
printf x >> "$HOME/download.portkit"
upload "$HOME/download.portkit" | grep 'Signature verification failed'
info=$(upload /feature.portkit)
request updates/version | grep '1.2.2'
request updates | grep '"available":null'
sig=$(echo "$info" | sed -n 's/.*"fingerprint":"\([0-9a-f]*\)".*/\1/p')
test "${#sig}" = 128
request updates/apply '{"fingerprint":"wrong","confirmed":true,"fromUpload":true}' | grep '409'
request updates/apply "{\"fingerprint\":\"$sig\",\"confirmed\":false,\"fromUpload\":true}" | grep '409'
request updates/apply "{\"fingerprint\":\"$sig\",\"confirmed\":true,\"fromUpload\":true}" | grep '202'
for i in {1..60}; do [ -f "$data/releases/1.2.2/current" ] && break; sleep 1; done
request updates | grep '"current":"1.2.3"'
upload /feature.portkit | grep 'Choose a release newer'
portkit version | grep '1.2.3'
cmp expected "$data/projects/redis-16379/portkit.json"
request monitor/exit '{"confirmed":true}' | grep '202'
sleep 3
launch
request updates/version | grep '1.2.3'
request monitor/exit '{"confirmed":true}' | grep '202'
sleep 3
# A missing trial JAR must restore the last confirmed release.
(cd "$root/App" && runtime/bin/java "-Dportkit.data=$data" -jar target/monitor-1.0.jar --activate 1.2.4-404 999999)
request updates/version | grep '1.2.3'
cmp expected "$data/projects/redis-16379/portkit.json"
echo "Update, CLI activation, restart, fallback and data checks passed."
