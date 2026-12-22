#!/bin/sh
# Run inside a disposable Linux container without a Docker socket.
set -eu
export HOME="/tmp/PortKit Test"
export PATH="/usr/bin:/bin"
unset JAVA_HOME
mkdir -p "$HOME"
cd "$HOME"
tar -xzf /installer.tar.gz
sh PortKit/install.sh
root="$HOME/.local/share/PortKit"
mkdir -p "$root/Data"
echo test > "$root/Data/keep"
sh PortKit/install.sh
test "$(cat "$root/Data/keep")" = test
export PATH="$HOME/.local/bin:$PATH"
portkit --help
if portkit-monitor --no-browser; then exit 1; fi
if printf 'c\n' | portkit-uninstall; then exit 1; fi
if printf 'd\n' | portkit-uninstall; then exit 1; fi
test -f "$root/App/.portkit-release"
printf '\n' | portkit-uninstall
test ! -e "$root/App"
test ! -L "$HOME/.local/bin/portkit"
test ! -L "$HOME/.local/bin/portkit-uninstall"
test ! -e "$HOME/.local/share/applications/portkit-monitor.desktop"
test ! -e "$HOME/.local/share/applications/portkit-uninstall.desktop"
test "$(cat "$root/Data/keep")" = test
echo 'Cancellation, offline delete rejection, keep and uninstall passed.'
sh PortKit/install.sh
# A fixture CLI handles every Docker call. No real Docker daemon is used.
export ID="$(printf '%064d' 1)"
export PROJECT="portkit-$(printf %s /demo | sha256sum | cut -c1-12)"
export VOL="${PROJECT}_postgres"
cat > "$HOME/.local/bin/docker" <<'DOCKER'
#!/bin/sh
set -eu
labels="{\"com.docker.compose.volume\":\"postgres\",\"com.docker.compose.project\":\"$PROJECT\",\"io.portkit.managed\":\"true\"}"
case "$*" in
  "context inspect "*) echo unix:///var/run/docker.sock ;;
  "ps -aq "*) if [ ! -f "$HOME/removed" ]; then echo "$ID"; fi ;;
  "inspect --type container $ID")
    cat <<EOF
[{"Id":"$ID","Config":{"Labels":{"com.docker.compose.project.working_dir":"/demo","com.docker.compose.service":"postgres","com.docker.compose.project":"$PROJECT","com.docker.compose.oneoff":"False","io.portkit.managed":"true"}},"HostConfig":{"PortBindings":{"5432/tcp":[{"HostIp":"127.0.0.1","HostPort":"15432"}]}},"State":{"Status":"running"}}]
EOF
    ;;
  "inspect --type container --format "*) echo "[{\"Type\":\"volume\",\"Name\":\"$VOL\"}]" ;;
  "volume ls "*) echo "$VOL" ;;
  "volume inspect --format "*) echo "$labels" ;;
  "volume inspect $VOL") echo "[{\"Name\":\"$VOL\",\"CreatedAt\":\"date\",\"Labels\":$labels}]" ;;
  "stop $ID"|"volume rm $VOL") echo "$*" >> "$HOME/actions" ;;
  "rm $ID") touch "$HOME/removed"; echo "$*" >> "$HOME/actions" ;;
  *) exit 2 ;;
esac
DOCKER
chmod +x "$HOME/.local/bin/docker"
if printf 'd\nDELETE 2\n' | portkit-uninstall; then exit 1; fi
test ! -e "$HOME/actions"
printf 'd\nDELETE 1\n' | portkit-uninstall
test "$(cat "$HOME/actions")" = "$(printf 'stop %s\nrm %s\nvolume rm %s' "$ID" "$ID" "$VOL")"
test ! -e "$root/App"
test "$(cat "$root/Data/keep")" = test
echo 'Confirmed deletion removed only the simulated server and its verified volume.'
sh PortKit/install.sh
# Exercise Spring Boot and CLI without exposing a host Docker daemon.
(
  cd "$root/App"
  runtime/bin/java "-Dportkit.data=$root/Data" -jar target/monitor-1.0.jar --launch --no-browser
)
test -s "$root/Data/monitor.log"
echo '["postgres:15432"]' > portkit.json
portkit kit --framework spring-boot-yml --save
grep -q 15432 application-portkit.yml
echo "Bundled runtime, install, upgrade, Docker check and YAML export passed."
