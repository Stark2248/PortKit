# PortKit Architecture

System design overview for PortKit. For current checkout state and feature notes, see [context.md](../context.md). For endpoints and request/response payloads, see [API_CONTRACTS.md](API_CONTRACTS.md).

## High-Level Topology

```text
React 18 dashboard ─┐
                    ├── HTTP 127.0.0.1:4781 ── Spring Boot monitor ── Docker CLI / Compose v2
Java 21 CLI ────────┘                                                        │
Developer application ────── 127.0.0.1:<host port> ──────────── service container
```

- **Direct port binding**: Developer applications connect directly to the container's published loopback port. PortKit does not proxy application traffic.
- **Single-origin monitor**: Spring Boot serves both the REST API (`/api/**`) and the compiled React dashboard (`static/app.js`) from `127.0.0.1:4781` (overridable via `--server.port`).
- **CLI client**: `PortKit/src/PortKit.java` handles arguments, prompts, local `portkit.json` project files, and calls the same monitor HTTP API on port `4781`.
- **Docker integration**: All container, image, volume, log, and stats operations invoke the local Docker CLI / Compose v2 via subprocesses with separate argument lists.

## Package & Module Boundaries

| Location | Responsibility |
| --- | --- |
| `PortKitMonitor/src/main/java/local/portkit/Application.java` | Spring startup, launcher, update activation, and uninstall entry points |
| `.../config/WebConfiguration.java` | Loopback-only host/origin/`X-PortKit` filter, CSP, `no-store` caching |
| `.../rest/` | Thin HTTP controllers (11 controllers covering servers, projects, images, logs, transfers, resources, clients, Kafka UI, LocalStack, monitor, updates) |
| `.../model/` | Shared request/response records and enums (`ServerRequest`, `CustomImageRequest`, `DropRequest`, `ProjectResult`, `ServiceType`) |
| `.../service/` | Catalog, templates, provisioning, port allocation, inventory, snapshots, data archives, resource alerts, client discovery, updates, cleanup |
| `.../integration/` | Docker subprocesses, image pulls, progress parsing, log streaming, metrics collection, desktop database clients |
| `.../platform/`, `.../launcher/` | OS detection, process lifecycle, release switching and rollback |
| `PortKitMonitor/src/main/resources/templates/` | Per-service Compose JSON and connection kit templates |
| `PortKitMonitor/ui/src/` | React 18 UI (`api/`, hooks, `components/`, `dialogs/`, `App.jsx`) |
| `PortKit/src/PortKit.java` | Standalone Java 21 CLI |
| `installers/` | Runtime bundling, OS installers, signing, update tests, uninstall logic |

## Core Runtime Flows

### 1. Built-in Service Provisioning

1. Dashboard/CLI loads catalog (`GET /api/catalog`) and previews settings (`POST /api/kit`).
2. Starting calls `POST /api/servers` (optionally with `operation=<uuid>` for progress polling via `GET /api/servers/progress`).
3. `ProvisioningService` acquires the shared provisioning lock, refreshes Docker inventory, resolves the host port, writes `projects/<service>-<port>/portkit.json`, and pipes generated Compose JSON to Docker Compose via stdin.
4. Preview ports may change if occupied before startup; callers use the final returned connection kit.
5. Managed services (16 IDs in `ServiceCatalog.java`) support versioned specs (`service@version` for PostgreSQL, MySQL, MongoDB). Some consoles are bundled inside the service container (Kafka, Redis); others run as companion containers grouped under the parent row (Mongo Express, phpMyAdmin, Kibana).

### 2. Custom Docker Hub Image Provisioning

1. Search calls `POST /api/images/search` (or `/search/text`).
2. Starting calls `POST /api/images/start` with repository, tag, container TCP port, optional host port, optional environment/volume/command, and explicit confirmation.
3. `CustomImage` creates a single-service Compose config under a temporary working directory so each instance has a distinct Compose project identity.
4. Shares the provisioning lock and progress tracking with built-in services.

### 3. Inventory & Lifecycle

- `ServerService` inspects Docker labels, Compose project identity, container IDs, and loopback bindings.
- Backend polls every 15s; open dashboard polls every 6s.
- Auto-stop is opt-in for managed services (30, 60, 240, or 480 minutes) and resets on open connections or incoming traffic.
- Closing the browser leaves the monitor running; **Exit Monitor** shuts down the backend while containers keep their state.

#### Shared workspace lifecycle

`WorkspaceService` stores many-to-many links by Docker container ID. New links protect a server. Start all reclaims visible members and starts stopped containers. Stop all releases visible members and stops a container only after every linked workspace has released it. The backend serializes these actions with membership changes. Workspace demand is explicit. Direct server actions and idle timers operate independently.

### 4. Resource Monitoring & Alerts

- `ResourceMonitor` samples managed containers via `DockerMetrics`.
- Live graphs use 10-second samples in memory for up to 24 hours. Disk scans normally run every five minutes.
- `UsageStore` saves daily records per container. `ServiceUsage` aggregates rolling windows up to 30 days, excluding Monitor downtime and intervals over 20 seconds. Global totals use Docker IDs so shared services count once.
- The memory budget triggers alerts. See [planned resource management](../task.md#resource-management-roadmap) for proposed automation.
- `ResourceAlerts` evaluates warning/critical thresholds and delays independently of the browser and persists rules/events in `resource-alerts.json`.

### 5. Snapshots, Data Export & Import

- **Snapshots** (`SnapshotService`): copies named volumes to `portkit-snap-*` volumes via a networkless helper container. Restore/reset take an automatic snapshot (`io.portkit.snapshot-auto`, keeping newest 3 per server) unless `keepCurrent` is `false`. Restore copies into the existing volume before removing old files.
- **Export/Import** (`TransferService`, `DataArchive`): export stops the server, writes a `.tar.gz` under `transfers/`, and issues a single-use token for `GET /api/exports/{token}`. Import validates checksum, metadata, and every archive path before stopping the server. Temporary files are cleaned up after use, after 1 hour, and on startup/exit.

## Persistent State & Storage Layout

PortKit has **no application database**. It persists small JSON files and delegates service data to Docker named volumes.

| Artifact | Location | Purpose |
| --- | --- | --- |
| Dashboard project manifest | `<monitor-dir>/projects/<service>-<port>/portkit.json` | Records service intent (including after failed startup) |
| CLI project manifest | `<project-dir>/portkit.json` | Groups project services; resolved path drives Compose identity |
| Auto-stop settings | `<monitor-dir>/portkit-autostop.json` | Persists idle preferences. Countdown restarts with Monitor |
| Volume map | `<monitor-dir>/portkit-volumes.json` | Maps Compose project identity to its folder |
| Console ports | `<monitor-dir>/portkit-console-ports.json` | Keeps companion/console ports stable |
| Resource alerts | `<monitor-dir>/resource-alerts.json` | Alert rules (keyed by container ID), active events, bounded history |
| Project workspaces | `<monitor-dir>/portkit-workspaces.json` | User-defined workspaces (name, description, color, assigned and released container IDs) |
| Usage history | `<monitor-dir>/usage-history/` | Daily binary files by container ID. Expired whole UTC days are pruned during sampling |
| Service data | Docker named volumes | Persistent data; retained on drop by default |
| Snapshots | `portkit-snap-*` Docker volumes | Named (never auto-pruned) and automatic backups |
| Transfer staging | `<monitor-dir>/transfers/` | Short-lived archive files for export/import |

Installed monitor data directories:
- **Windows**: `%LOCALAPPDATA%\PortKit\Data`
- **macOS**: `~/Library/Application Support/PortKit/Data`
- **Linux**: `~/.local/share/PortKit/Data`

## Security Architecture

- Monitor binds to `127.0.0.1` only (`server.address=127.0.0.1`).
- `WebConfiguration` enforces `Host: 127.0.0.1:<port>` on all requests (redirecting `GET http://localhost:<port>` to `127.0.0.1`).
- All `POST` requests require both `Origin: http://127.0.0.1:<port>` and `X-PortKit: monitor` (except download tokens on `GET /api/exports/{token}`).
- Responses send `Cache-Control: no-store` and a strict CSP (`default-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'`).
- Spring Boot disables raw exception message exposure (`server.error.include-message=never`).

## Updates & Recovery

- Signed `.portkit` archives (max 64 MiB) update the monitor and CLI across Windows, macOS, and Linux.
- The launcher activates staged binaries after verifying startup and attempts rollback to the previous release on failure.
- Rollback covers application binaries only; project manifests and Docker volumes remain untouched.
