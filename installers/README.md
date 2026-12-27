# PortKit offline installers

Section 9 of the [PortKit code tour](../README.md) explains update verification, activation, rollback and uninstall.

Choose the file for your system from the local `installers/dist/` output after [building the installers](#rebuilding-installers). Each installer contains PortKit Monitor, its React dashboard, the Java CLI and a private Eclipse Temurin 21 runtime. No Java, React, Node.js, npm or Maven setup is needed on the target machine. A local Docker engine with the Docker CLI, Linux containers and Compose v2 must be available for PortKit. Uncached service images require network access.

| Platform | Installer | Installation |
| --- | --- | --- |
| Windows | x64 or aarch64 MSI | Run the installer and open PortKit Monitor from Start. Open a new terminal for the CLI. |
| macOS | aarch64 for Apple Silicon or x64 for Intel | Extract the ZIP. Keep the files together and run Install PortKit.command. Open PortKit Monitor in ~/Applications. |
| Linux with glibc | x64 or aarch64 tar.gz | Extract and run `sh PortKit/install.sh`. Use the application menu or `~/.local/bin/portkit-monitor`. |

Exit the previous monitor before updating. The dashboard runs on http://127.0.0.1:4781/. Use `portkit --help` in a new Windows terminal or `~/.local/bin/portkit --help` on Unix. The Unix installers leave shell startup files untouched. See [usage and removal](USAGE.txt) for paths and upgrade behavior. These local builds are unsigned and the macOS app is not notarized. Managed devices may block them.

## Releasing a feature without another installer

Install version 1.2.2 or later for direct file selection. On versions 1.2.0 and 1.2.1, use the folder method once to install the signed 1.2.2 update or a newer release. Earlier versions need the installer. Development launches support preview only. Use the installed monitor from the Start menu, ~/Applications or the Linux applications menu. For an existing installation, exit the monitor before upgrading and keep the existing projects and Docker volumes.

After editing the React UI, Spring Boot application or Java CLI, run this from the workspace root in PowerShell 7 on Windows, macOS or Linux. Use a new, increasing version for every release.

```powershell
pwsh -File ./installers/release.ps1 -Version 1.2.20 -Notes "Describe the new feature here"
```

This rebuilds the CLI and dashboard, runs the React and Maven tests, packages the monitor and signs one file for all six platforms. For a fresh checkout install UI dependencies with `npm --prefix PortKitMonitor/ui ci` first (use `npm.cmd` on Windows if needed). Use `-Offline` when the dependencies are already cached. An existing release file is never overwritten.

* **Update from file** lets users pick a signed .portkit file from anywhere, including Downloads. For a test, select installers/dist/PortKit-1.2.3.portkit in the installed 1.2.2 dashboard. The browser sends the file to the local monitor for signature and version checks. The monitor keeps one verified preview in memory and leaves the shared update folder unchanged. Files larger than 64 MiB, unsigned files and older or equal versions are rejected.
* **Check for updates** scans the configured folder. Copy the file there using its original name, or append `-PublishTo "$HOME\PortKit Updates"` to the release command. On installed 1.2.0 and 1.2.1 monitors, use this method once with installers/dist/PortKit-1.2.2.portkit.
* **Shared distribution** sets `PORTKIT_UPDATE_DIR` to a mounted folder before launching the monitor on each machine. Publish to that folder with `-PublishTo`. The publisher needs write access and clients need read access. A check only reads this folder. There is no Internet update service.

Open **Updates**, review the latest signed version and notes, then select **Update → Install and restart**. If the dialog was already open, use **Check for updates**. Changes take effect after the local monitor restarts. Verify the version in Updates or run `portkit --version`. Existing containers and named volumes stay in place. Monitor remembers auto-stop preferences and starts a fresh idle interval after restart. Applying a package does not run Docker Compose or migrate existing databases.

The launcher keeps release files in `Data/releases/<installer-version>` and switches the active version after the new monitor passes its startup check. A failed trial attempts to restore the previous release. Check `Data/monitor.log` after any failure. Old releases are retained for recovery. Updates to the bundled Java runtime, bootstrap, native shortcuts, installer or uninstaller require a new installer.

**Publisher key** — Keep a secure backup of `~/.portkit-signing/release.pem` on the publisher machine. It is a private signing key stored outside this project. Never distribute it. The installed app trusts the matching public key in `PortKitMonitor/src/main/resources/release.pub`. A different key requires redistributing a trusted installer. The signed update is independent of OS-level signing of the installer.

## Uninstalling 1.1.0 and later

Exit Monitor first. On Windows choose **Uninstall** for PortKit in Installed Apps. On macOS open **Uninstall PortKit.command** in ~/Applications. On Linux select **Uninstall PortKit** in the application menu. The terminal command on macOS and Linux is `~/.local/bin/portkit-uninstall`.

* **Keep** removes the app and its shortcuts. This default works without Docker and leaves containers, their current state and volumes intact.
* **Delete** lists verified servers across all local PortKit projects and their named volumes, including detached volumes labeled by PortKit. Only type the displayed confirmation if you want to permanently remove every listed item. This requires local Docker access. A failed check stops the uninstall. Earlier deletions cannot be rolled back if Docker fails partway through.
* **Cancel** leaves the app installed. On Windows a cancelled custom action may be reported as an interrupted uninstall.

The process preserves source directories, project manifests, exported kits, logs, upgrade backups, Docker images and unverified detached volumes. Silent MSI removals, repairs and upgrades skip interactive Docker cleanup. Version 1.0.0 installations must be upgraded to get this prompt.

## Rebuilding installers

Use PowerShell 7, JDK 21, Maven, Node.js with npm, Python 3.11+ and curl. Run from the repository root. Windows hosts can build all six targets and need .NET Framework for WiX. macOS and Linux hosts build the four Unix archives by default. On Windows use `npm.cmd` and `python` if needed.

```powershell
npm --prefix PortKitMonitor/ui ci
pwsh -File ./installers/build.ps1
python3 installers/verify.py
```

For a single target, run `pwsh -File ./installers/build.ps1 -Targets linux-x64`, for example. The verification script expects all four Unix archives.

The build stages Spring Boot separately from the development monitor. It verifies pinned runtime archives and downloads WiX only for Windows targets. Update download.ps1 and runtimes.json together when refreshing Java. The distribution includes SHA256SUMS.txt.

The Unix archive test checks the CPU type of each Java binary, executable modes, application metadata and both JARs. For a Linux integration test, mount the Linux installer as /installer.tar.gz and [test-linux.sh](test-linux.sh) as /test.sh in a fresh disposable Linux container of the matching architecture. Run `sh /test.sh` without mounting Docker's socket. It tests install, reinstall, missing Docker, backend startup and CLI export.
