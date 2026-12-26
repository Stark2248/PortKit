---
name: portkit-dev
description: >-
  Guides development, testing, architecture changes, managed service additions,
  and safety checks in the PortKit repository (Java 21 CLI, Spring Boot monitor,
  React 18 dashboard, and Docker Compose v2). Use when working on PortKit code,
  running its build or test suites, adding a managed service, diagnosing Windows
  build/test issues, or preparing a requested PR or release.
---

# PortKit Development

Canonical project skill for PortKit. Compatible with the Agent Skills format
used by **Codex**, **OpenCode**, **Antigravity**, and **Claude Code** (via
`.claude/skills/portkit-dev/SKILL.md`).

For full background, consult [instruction.md](../../../instruction.md) and
[context.md](../../../context.md) at the repository root. Use [task.md](../../../task.md) for roadmap status and outstanding checks. Focused reference docs:
- [docs/ARCHITECTURE.md](../../../docs/ARCHITECTURE.md) — system design, flows, storage layout, security
- [docs/API_CONTRACTS.md](../../../docs/API_CONTRACTS.md) — REST endpoints, headers, records, streaming
- [docs/TECH_STACK.md](../../../docs/TECH_STACK.md) — verified versions and runtime defaults
- [docs/CODING_STANDARDS.md](../../../docs/CODING_STANDARDS.md) — layering, safety, testing rules
- [docs/DECISIONS.md](../../../docs/DECISIONS.md) — key technical decisions

Local files and the
current Git branch always take precedence over doc snapshots.

## 1. Start Every Session Safely

Run these read-only checks from the repository root before editing:

```powershell
git status -sb
git log -3 --oneline
git diff --stat
git diff --cached --stat
```

- Preserve pre-existing uncommitted edits and keep unrelated changes out of commits.
- Treat this repo as public: never commit machine-specific paths, private keys, local data, logs, or generated credentials.
- Do not start a release, publish artifacts, push, or modify existing Docker projects unless the user explicitly asks.

## 2. Change Placement

- **Shared backend logic (`PortKitMonitor/src/main/java/local/portkit/service/`)**: Put validation, port selection, provisioning, and connection settings in Spring Boot. Keep controllers (`rest/`) thin.
- **Docker integration (`integration/`)**: Pass Docker arguments separately (no shell concatenation) and build Compose configs with a JSON serializer.
- **CLI (`PortKit/src/PortKit.java`)**: Keep focused on arguments, prompts, project file I/O, and output.
- **Dashboard (`PortKitMonitor/ui/src/`)**: Put requests in `api/`, workflow state in hooks or owning components, reusable views in `components/`, and modals in `dialogs/`. Always rebuild the React bundle after editing `ui/src/`; `static/app.js`, JARs, and `dist/` are build outputs.
- **Compatibility**: Preserve existing `portkit.json` manifests, service IDs, Docker labels, and volume names. Check behavior with stopped servers and prior installations when changing discovery or storage.
- **Docs**: Update the relevant README and `context.md` when behavior changes.

## 3. Add a Managed Service

If an image works with its default command and one TCP port, try **Search Docker Hub → Run custom image** before adding a built-in template. Otherwise:

1. Register the service ID, display name, and internal port in `PortKitMonitor/src/main/java/local/portkit/service/ServiceCatalog.java`.
2. Add a template directory under `PortKitMonitor/src/main/resources/templates/` modeled on an existing service (Compose JSON, loopback port mapping, storage, health check, connection settings using `{{port}}`). Spring Boot YAML is generated from properties.
3. Check combined project kits for conflicts and update the primary SQL database rule in `ProjectService` if applicable.
4. Wire console discovery and lifecycle in `ServerConsoles` when needed; verify startup, reconnect, stop, restart, drop, and that companions never appear as a second server.

## 4. Data Safety & Security Guardrails

- Keep the monitor (`127.0.0.1:4781`) and published service ports on loopback.
- Preserve host, origin, and `X-PortKit` checks in `WebConfiguration.java`.
- Validate image names, ports, and tags on the backend. Keep credentials and raw Docker diagnostics out of errors and test reports.
- Recheck container identity and port before destructive operations. Keep the separate confirmation for permanent volume deletion.
- Use disposable projects and test-owned storage. Never clean up unrelated containers or volumes.
- Keep signing keys outside the workspace (e.g., `$HOME/.portkit-signing/release.pem`).

## 5. Verification

Run from the workspace root (on Windows prefer PowerShell 7; `build.ps1` also supports PowerShell 5.1; on macOS/Linux use `sh PortKit/build.sh`, `npm`, `mvn`):

| Area | Command |
| --- | --- |
| UI / API client | `npm.cmd --prefix PortKitMonitor/ui test` then `npm.cmd --prefix PortKitMonitor/ui run build` |
| Backend | `mvn.cmd -f PortKitMonitor/pom.xml test` |
| CLI | `./PortKit/build.ps1` then `./PortKit/test.ps1` (monitor running, port 6379 free) |
| Offline CLI drop check | `./PortKit/test.ps1 -DropOnly` |
| Staged build | `./installers/compile.ps1 -Offline` (when Maven deps are cached) |

Opt-in live Docker tests (inspect first; may pull images and manage test containers/volumes):

```powershell
mvn.cmd -f PortKitMonitor/pom.xml "-Dcustom.docker.test=true" "-Dtest=CustomImageTest" test
```

For the [shared Kafka test](../../../PortKitMonitor/README.md#sharing-services-across-workspaces), use `-Dshared.kafka.docker.test=true` with `-Dtest=SharedKafkaDockerTest`. Other flags: `search.docker.test`, `services.docker.test`, `metrics.docker.test`, `logs.docker.test`, `port.docker.test`.

### Windows Notes

- If PowerShell reports `java : Property settings:`, check `Get-Command java,javac,jar` and `PortKit/build.ps1`.
- Without symlink privileges, `ProjectFoldersTest.java` isolates and skips just the symlink case. Check Surefire reports before claiming every test ran.

## 6. GitHub & Releases

- Work on a focused branch off an up-to-date `main` when preparing a PR; stage explicit paths and inspect `git diff --cached`.
- Check branch protection before opening PRs: `main` requires code owner approval (`@Stark2248`), and GitHub blocks self-approval.
- For requested releases only, follow **Package a requested release** in [instruction.md](../../../instruction.md).

## 7. Reporting Back

At the end of a task, report:
- Changed paths
- Tests run (and exact pass/skip counts when available)
- Skipped checks and why
- Remaining risks or follow-ups
