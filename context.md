# PortKit project context

**Shared services** — Workspace membership is additive. `WorkspaceService` serializes membership and lifecycle changes, persists released server IDs in `portkit-workspaces.json`, and checks other memberships before stopping a container. See [shared services](PortKitMonitor/README.md#sharing-services-across-workspaces).

**Service usage** — Per-server **Metrics → Usage** shows runtime and resource summaries. `UsageStore` persists `ResourceMonitor` samples locally by container ID. `ServiceUsage` aggregates up to 30 days on demand without extra Docker calls. See [usage semantics](PortKitMonitor/README.md#service-usage-statistics).

PortKit runs development dependencies on a local Docker engine. A developer can start a server, get the connection settings for an application, and manage the container from a browser or Java CLI. The application connects directly to the published Docker port. PortKit does not proxy application traffic.

## Handoff snapshot

This is one [GitHub repository](https://github.com/Stark2248/PortKit) containing the Java CLI, Spring Boot monitor, React dashboard, installers and documentation. The repository was public at the last GitHub check. The root has an Apache 2.0 [license](LICENSE). Verify current state with Git before making changes.

- **Last observed checkout** — `main` at `3359a7a` includes the collaborator's three merged PRs and [.github/CODEOWNERS](.github/CODEOWNERS). Earlier notes describing PRs 2 and 3 as open are obsolete.
- **Windows compatibility** — [PortKit/build.ps1](PortKit/build.ps1) locates the JDK packaging tool when Oracle's Windows PATH shim omits it. [ProjectFoldersTest.java](PortKitMonitor/src/test/java/local/portkit/service/ProjectFoldersTest.java) isolates the symlink check so missing Windows privileges skip just that case.
- **Release state** — The base installer is 1.2.2. Local signed updates in `installers/dist/` include 1.2.15 (monitoring), 1.2.16 (collaborator features) and 1.2.17 (notes say “Test Release”). Both 1.2.16 and 1.2.17 passed signature verification. Check the dashboard header or installed `portkit --version` for the active version. The development JAR name `monitor-1.0.jar` comes from Maven.
- **Last validation** — The 1.2.16 build passed 30 React tests and 96 Java tests, with 12 Java tests skipped. The collaborator's GitHub run passed four live database jobs. Its macOS job was cancelled. A full local database transfer test was not completed. Recheck CI for the commit you work on.
- **Next work** — No feature is currently assigned. Project workspaces, an opt-in wake-on-connection proxy, usage-based sleeping and automatic GitHub release numbering were discussed only. Existing project grouping, alerts and idle shutdown already work. The memory budget alerts users and does not enforce a hard limit.

For build commands, test selection, and release procedures, see [instruction.md](instruction.md). For a longer example with source screenshots, open [PortKit-guide.html](PortKit-guide.html).

## Runtime architecture

```text
React dashboard ─┐
                 ├── HTTP 127.0.0.1:4781 ── Spring Boot ── Docker CLI / Compose v2
Java CLI ────────┘                                              │
Developer application ── 127.0.0.1:<host port> ────────── service container
```

The monitor uses Java 21 and Spring Boot 3.5.16. It serves the compiled React 18 dashboard and REST endpoints from the same origin. Node.js and esbuild build the UI. Installed users need a local Docker engine with Linux containers, Docker CLI, and Compose v2. The Windows, macOS, and Linux packages include Java and the UI. Image architecture support varies by service.

## Source map

| Start here | What it owns |
| --- | --- |
| [Application.java](PortKitMonitor/src/main/java/local/portkit/Application.java) | Spring startup, launcher, update activation, and uninstall entry points |
| [rest](PortKitMonitor/src/main/java/local/portkit/rest) and [model](PortKitMonitor/src/main/java/local/portkit/model) | HTTP contracts, request records, and responses |
| [service](PortKitMonitor/src/main/java/local/portkit/service) | Catalog, templates, provisioning, allocation, inventory, client discovery, updates, and cleanup |
| [integration](PortKitMonitor/src/main/java/local/portkit/integration) | Docker subprocesses, image pulls, progress parsing, log streaming, and desktop clients |
| [platform](PortKitMonitor/src/main/java/local/portkit/platform) and [launcher](PortKitMonitor/src/main/java/local/portkit/launcher) | OS detection, process lifecycle, and release switching |
| [templates](PortKitMonitor/src/main/resources/templates) | Per-service Compose and connection files, plus bundled UI build instructions |
| [React source](PortKitMonitor/ui/src) | `App.jsx` selects dialogs. Hooks coordinate workflows. API modules call Spring. Components and styles render the dashboard. |
| [PortKit.java](PortKit/src/PortKit.java) | Java CLI, project file I/O, prompts, and kit export |
| [installers](installers/README.md) | Runtime bundling, platform installers, signing, update tests, and uninstall behavior |

## Two ways to provision a server

### Built-in service

**New server → PortKit services** loads `GET /api/catalog`. The form requests a preview from `POST /api/kit`. Starting calls `POST /api/servers`. [ProvisioningService](PortKitMonitor/src/main/java/local/portkit/service/ProvisioningService.java) refreshes Docker inventory, resolves the host port, saves a manifest, and sends generated Compose JSON through standard input. The preview port can change before startup. Use the final connection kit.

The 16 managed service IDs come from [ServiceCatalog](PortKitMonitor/src/main/java/local/portkit/service/ServiceCatalog.java).

| Group | IDs |
| --- | --- |
| Databases and cache | `postgres`, `pgvector`, `oracle`, `mysql`, `sqlserver`, `mongodb`, `redis` |
| Messaging and test email | `kafka`, `rabbitmq`, `mailpit` |
| Search, storage, identity, and AWS emulation | `elasticsearch`, `minio`, `keycloak`, `localstack` |
| Monitoring | `prometheus`, `grafana` |

PostgreSQL supports 16 and 17, MySQL supports 8.4 and 8.0, and MongoDB supports 8.0 and 7.0. Use `service@version` to request a version. Unversioned services retain their original volume names. Check `ServiceCatalog.volumePart` and the existing data before changing versions.

Connection kits cover Spring Boot properties and YAML, Django, Express.js and environment files. [Kits](PortKitMonitor/src/main/java/local/portkit/service/Kits.java) generates SQLAlchemy, Prisma, Go and .NET settings from environment data. Local credentials are development defaults. SQL Server Developer needs explicit license acceptance and a Linux x86-64 Docker engine. Its earlier live startup test was blocked by an interrupted registry download.

Kafka and Redis bundle their respective UIs in the same container. Mongo Express, phpMyAdmin, and Kibana use companion containers grouped under the parent dashboard row. LocalStack lists S3, SQS, SNS, and DynamoDB resources in `us-east-1`. See [the service guide](README.md#additional-services) for ports and console access.

### Custom Docker Hub image

**New server → Search Docker Hub** calls `POST /api/images/search`. Search is also available through `portkit search nginx --official`. **Run custom image** in the dashboard sends the repository, tag, container TCP port, optional host port, and confirmation to `POST /api/images/start`.

[CustomImage.java](PortKitMonitor/src/main/java/local/portkit/service/CustomImage.java) builds a single-service Compose configuration. For example, `nginx:alpine` can map localhost port 8080 to container port 80. A temporary working directory gives each instance a distinct Compose project identity. Docker metadata supplies the dashboard row after a monitor restart.

Custom images can have environment variables, one named volume, and a command. The volume carries the `io.portkit.custom-volume` label. A `portkit.json` can hold one custom image next to managed services. PortKit exposes one TCP port and provides a generic environment file. Custom images have no host mounts or auto-stop. A running container may still be waiting for the application to listen. Inspect **Logs** if a connection fails.

Both paths share the provisioning lock and report download and extraction progress through `GET /api/servers/progress?operation=<uuid>`. Cached tags are reused. Some known images have pinned registry fallbacks. Uncatalogued Docker Hub tags can retry a transient download failure once at the original registry.

## Collaborator features to know

| Workflow | Entry points and behavior |
| --- | --- |
| Project dashboard | [ProjectGroup.jsx](PortKitMonitor/ui/src/components/ProjectGroup.jsx) groups servers. [ProjectKitDialog.jsx](PortKitMonitor/ui/src/dialogs/ProjectKitDialog.jsx) handles project connection settings. |
| CLI diagnostics and launch | `portkit doctor --json`, `portkit list --json` and `portkit status --json` support diagnostics. `portkit run --project DIR -- COMMAND` starts a project's services and passes settings to the child process. Options after `--` belong to the child. |
| Data operations | [DataDialog.jsx](PortKitMonitor/ui/src/dialogs/DataDialog.jsx) and [SavedDataDialog.jsx](PortKitMonitor/ui/src/dialogs/SavedDataDialog.jsx) cover server data and retained volumes. The CLI supports seed, snapshot, snapshots, restore, reset, export-data and import-data. |
| Export formats | `portkit export` generates Compose configuration. `portkit export-data` creates a database volume archive. A signed `.portkit` file updates the application. Treat exported configuration and data as private. |

## State and lifecycle

| State | Location and behavior |
| --- | --- |
| Dashboard projects | Built-in services write `projects/<service>-<port>/portkit.json` under the monitor working directory. A manifest records intent, including after failed startup. |
| CLI projects | The CLI writes `portkit.json` in the current directory or `--project` directory. A project can group services with one primary SQL database. Its resolved path determines Compose identity. Moving it can select different volumes. |
| Inventory | [ServerService](PortKitMonitor/src/main/java/local/portkit/service/ServerService.java) checks Docker labels, project identity, container IDs, and loopback bindings. The backend polls every 15 seconds and the open dashboard requests rows every 6 seconds. |
| Timers and logs | Auto-stop is opt-in for managed services. Open connections or incoming traffic reset the timer (30, 60, 240 or 480 minutes). `portkit-autostop.json` keeps the choice across monitor restarts and the countdown starts again. `POST /api/servers/{id}/logs` streams newline-delimited JSON. |
| Snapshots and saved data | [SnapshotService](PortKitMonitor/src/main/java/local/portkit/service/SnapshotService.java) copies volumes to `portkit-snap-*` volumes with a helper container that has no network. Restore and reset first make an automatic snapshot (`io.portkit.snapshot-auto`) unless the request sends `keepCurrent: false`. The newest three per server are kept. Named snapshots are never removed automatically. Restore copies into the existing volume before it removes old files, because Docker cannot remove a volume that a container references. `portkit-volumes.json` maps a Compose project to its folder and `portkit-console-ports.json` keeps console ports stable. |
| Data export and import | `POST /api/servers/{id}/export` stops the server, writes the volume to a temporary file under `transfers/` and returns a single-use token for `GET /api/exports/{token}`. `POST /api/servers/{id}/import` receives a file. [DataArchive](PortKitMonitor/src/main/java/local/portkit/service/DataArchive.java) checks its checksum, metadata and every path before the server stops. Temporary files are removed after use, after an hour, and at start and exit. |
| Persistent data | Managed services use Docker named volumes. Drop keeps the volume by default. Permanent deletion requires matching the port and verifying the volume. Custom drop loses the writable container layer. Image-created volumes may remain detached. |

Closing the browser leaves the monitor running. **Exit Monitor** stops the backend and CLI access while Docker containers retain their state. Installed data directories are `%LOCALAPPDATA%\PortKit\Data` on Windows, `~/Library/Application Support/PortKit/Data` on macOS, and `~/.local/share/PortKit/Data` on Linux.

## Resource monitoring

[ResourceMonitor](PortKitMonitor/src/main/java/local/portkit/service/ResourceMonitor.java) samples managed containers through [DockerMetrics](PortKitMonitor/src/main/java/local/portkit/integration/DockerMetrics.java). The dashboard reads `GET /api/resources` and `GET /api/resources/{id}/history?minutes=15`. Use `all` for the combined scope. CPU measures percentage points per core, and memory and disk use MiB. Samples are held in memory for up to 24 hours.

`POST /api/resources/{id}/alerts` configures warning and critical levels plus a delay. The global memory budget maps to the critical memory level. [ResourceAlerts](PortKitMonitor/src/main/java/local/portkit/service/ResourceAlerts.java) stores rules, active events and a bounded event history in `resource-alerts.json` in the monitor working directory. Rules are keyed by container ID. The monitor evaluates alerts independently of the browser. See [resource graphs and alerts](README.md#resource-graphs-and-alerts).

## Updates and recovery

**Check for updates** scans a local or mounted folder configurable through `PORTKIT_UPDATE_DIR`. **Update from file** accepts a signed `.portkit` package up to 64 MiB. The installed launcher activates the staged monitor and CLI after a successful startup check. A failed trial attempts to restore the previous release. This rollback covers application binaries only.

Feature updates preserve projects and Docker volumes. Bundled runtime, native launcher, and installer changes require a rebuilt installer. Uninstall defaults to keeping servers and data. See [installer usage](installers/USAGE.txt) for recovery paths and removal options.
