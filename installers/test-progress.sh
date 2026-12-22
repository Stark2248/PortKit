#!/bin/bash
# Run inside a disposable offline container with the built monitor mounted at /monitor.jar.
set -euo pipefail
cd /tmp
export PATH="/tmp:$PATH"
cat > docker <<'FAKE'
#!/bin/bash
case "$1" in
  version) echo linux/amd64 ;;
  ps|image) ;;
  tag) [[ "$2" == ghcr.io/gvenzl/oracle-free@sha256:* && "$3" == gvenzl/oracle-free:23-slim ]] ;;
  compose)
    config=$(cat)
    if [[ "$*" == *'up -d --pull never'* ]]; then sleep 1; exit 0; fi
    if [[ "$config" != *ghcr.io* ]]; then
      echo '{"error":true,"message":"Get https://example.invalid/?Signature=private: EOF"}' >&2
      exit 1
    fi
    echo '{"id":"710f3da1112f","text":"Downloading","current":50,"total":100}' >&2
    sleep 1
    echo '{"id":"710f3da1112f","text":"Extracting","current":1}' >&2
    sleep 1
    echo '{"id":"710f3da1112f","text":"Pull complete"}' >&2 ;;
  *) exit 1 ;;
esac
FAKE
chmod +x docker
java -jar /monitor.jar > monitor.log 2>&1 &
trap 'echo "Failed at line $LINENO"; grep -E "HTTP/|error" result | cut -c1-180; grep stage events | sort -u | head' ERR
request() {
  local method=GET body="${2:-}"
  if [ -n "$body" ]; then method=POST; fi
  exec 3<>/dev/tcp/127.0.0.1/4781 || return 1
  printf '%s /api/%s HTTP/1.1\r\nHost: 127.0.0.1:4781\r\nOrigin: http://127.0.0.1:4781\r\nX-PortKit: monitor\r\nContent-Type: application/json\r\nContent-Length: %s\r\nConnection: close\r\n\r\n%s' "$method" "$1" "${#body}" "$body" >&3
  cat <&3
  exec 3>&-
}
for i in {1..35}; do if request catalog >/dev/null 2>&1; then break; fi; sleep 1; done
id=3face834-c876-4122-9a03-8bdc88aab1e2
request "servers?operation=$id" '{"service":"oracle","port":11521,"framework":"spring-boot"}' > result &
job=$!
while kill -0 "$job" 2>/dev/null; do
  request "servers/progress?operation=$id" >> events
  sleep .15
done
wait "$job"
grep -q 'FREEPDB1' result
grep -q '"registry":"ghcr.io"' events
grep -q '"bytes":50' events
grep -q '"downloaded":1,"extracted":0' events
grep -q '"stage":"starting"' events
if grep -q 'private' events; then exit 1; fi
request "servers/progress?operation=$id" > final-state
grep -q '"stage":"idle"' final-state
echo 'Passed simulated Oracle retry, download, extraction, startup, kit and progress cleanup.'
