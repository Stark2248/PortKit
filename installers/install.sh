#!/bin/sh
set -eu
umask 077
cd "$(dirname "$0")"
case "$(uname -s)-$(uname -m)" in
  Darwin-arm64) target=mac-aarch64 ;;
  Darwin-x86_64) target=mac-x64 ;;
  Linux-x86_64) target=linux-x64 ;;
  Linux-aarch64|Linux-arm64) target=linux-aarch64 ;;
  *) echo 'Unsupported system or processor.' >&2; exit 1 ;;
esac
if [ "$target" != '@TARGET@' ]; then
  echo "Please download the PortKit installer for $target." >&2
  exit 1
fi
case "$target" in
  mac-*) root="$HOME/Library/Application Support/PortKit"; shortcut="$HOME/Applications/PortKit Monitor.app" ;;
  linux-*) root="$HOME/.local/share/PortKit"; shortcut="$HOME/.local/share/applications/portkit-monitor.desktop" ;;
esac
bin="$HOME/.local/bin"
mkdir -p "$root" "$bin" "$(dirname "$shortcut")"
if [ -L "$root/App" ] || { [ -e "$root/App" ] && [ ! -f "$root/App/.portkit-release" ]; }; then
  echo "The destination $root/App is already in use." >&2
  exit 1
fi
if [ -e "$shortcut" ] && [ ! -f "$root/App/.portkit-release" ]; then
  echo "The shortcut $shortcut already exists." >&2
  exit 1
fi
if [ "$target" = mac-x64 ] || [ "$target" = mac-aarch64 ]; then
  removal="$HOME/Applications/Uninstall PortKit.command"
else
  removal="$HOME/.local/share/applications/portkit-uninstall.desktop"
fi
if [ -e "$removal" ] && ! cmp -s "$removal" "$root/App/bin/portkit-uninstall" && ! grep -qx 'X-PortKit-Uninstall=true' "$removal"; then
  echo "Will not overwrite $removal." >&2
  exit 1
fi
for name in portkit portkit-monitor portkit-uninstall; do
  link="$bin/$name"
  if { [ -e "$link" ] || [ -L "$link" ]; } && [ "$(readlink "$link" || :)" != "$root/App/bin/$name" ]; then
    echo "Will not overwrite $link." >&2
    exit 1
  fi
done
stage=$(mktemp -d "$root/install.XXXXXXXX")
tar -xzf payload.tar.gz -C "$stage"
case "$target" in
  mac-*) java=runtime/Contents/Home/bin/java ;;
  linux-*) java=runtime/bin/java ;;
esac
"$stage/App/$java" -jar "$stage/App/portkit.jar" --help >/dev/null
if [ -d "$root/App" ]; then
  echo "Preserving the previous app in $stage/previous. Restart the monitor after updating."
  mv "$root/App" "$stage/previous"
fi
mv "$stage/App" "$root/App"
for name in portkit portkit-monitor portkit-uninstall; do
  if [ ! -L "$bin/$name" ]; then ln -s "$root/App/bin/$name" "$bin/$name"; fi
done
case "$target" in
  mac-*)
    if [ -e "$shortcut" ]; then mv "$shortcut" "$stage/previous.app"; fi
    mv "$stage/PortKit Monitor.app" "$shortcut"
    cp "$root/App/bin/portkit-uninstall" "$stage/remove.command"
    chmod +x "$stage/remove.command"
    mv "$stage/remove.command" "$removal"
    ;;
  linux-*)
    cat > "$stage/launcher.desktop" <<'EOF'
[Desktop Entry]
Type=Application
Name=PortKit Monitor
Comment=Manage local development servers
Exec=/bin/sh -c "cd ~ && exec ./.local/bin/portkit-monitor"
Terminal=false
Categories=Development;
EOF
    mv "$stage/launcher.desktop" "$shortcut"
    cat > "$stage/uninstall.desktop" <<'EOF'
[Desktop Entry]
Type=Application
Name=Uninstall PortKit
Exec=/bin/sh -c "cd ~ && exec ./.local/bin/portkit-uninstall"
Terminal=true
Categories=Development;
X-PortKit-Uninstall=true
EOF
    mv "$stage/uninstall.desktop" "$removal"
    ;;
esac
rmdir "$stage" 2>/dev/null || :
echo "PortKit installed. Start Docker with Compose v2 and open PortKit Monitor."
echo "Terminal launcher: $bin/portkit-monitor"
echo "CLI: $bin/portkit --help"
case ":$PATH:" in
  *":$bin:"*) ;;
  *) echo 'For short commands, add this line to your shell profile: export PATH="$HOME/.local/bin:$PATH"' ;;
esac
