# PortKit Technical Decisions

Short architectural decision log capturing key choices reflected in the current codebase.

## 1. Direct Loopback Ports (No Application Traffic Proxy)

- **Decision**: Developer apps connect directly to `127.0.0.1:<host port>` published by Docker.
- **Why**: Keeps PortKit out of the data path, avoids extra latency/failure modes, and works identically whether or not the monitor UI is open.
- **Trade-off**: Dynamic wake-on-connection proxying is not built in (would require an opt-in proxy later).

## 2. Loopback-Only API with Host, Origin & `X-PortKit` Checks

- **Decision**: Bind Spring Boot to `127.0.0.1`, enforce `Host: 127.0.0.1:<port>` (redirecting `GET localhost`), and require `Origin: http://127.0.0.1:<port>` plus `X-PortKit: monitor` on all `POST` requests.
- **Why**: Prevents DNS rebinding and cross-site request forgery against a local daemon that controls Docker.
- **Exception**: `GET /api/exports/{token}` uses a single-use random token so browser file downloads can proceed without custom headers.

## 3. JSON State Files + Docker Volumes (No Embedded Database)

- **Decision**: Store small monitor metadata in JSON files (`portkit.json`, `portkit-autostop.json`, `portkit-volumes.json`, `portkit-console-ports.json`, `resource-alerts.json`) and delegate all service data to Docker named volumes.
- **Why**: Zero schema migration burden, easy inspection/backup, and small runtime footprint.
- Live graphs keep 24 hours in memory. Daily binary files preserve 30 days of usage summaries across restarts without a database dependency. Container recreation starts new history.
- Workspace links and released IDs persist in `portkit-workspaces.json`. Explicit workspace actions determine demand because direct client connections do not identify their workspace.

## 4. Compose JSON via Stdin + Separate Subprocess Arguments

- **Decision**: Build Compose configs with a JSON serializer and pass them to Docker Compose over stdin while invoking Docker with separate argument arrays.
- **Why**: Prevents command injection and YAML/JSON formatting bugs from user-supplied image names, tags, env vars, or commands.

## 5. Managed Templates Alongside Custom Docker Hub Images

- **Decision**: Maintain curated templates for 16 common services (`ServiceCatalog.java`), while supporting arbitrary single-port Docker Hub images via `CustomImage.java`.
- **Why**: Curated services get tuned health checks, consoles, and framework kits; custom images handle the long tail without multiplying template maintenance.

## 6. Safety-First Destructive Operations & Automatic Backups

- **Decision**:
  - Dropping a server retains its Docker named volume by default.
  - Permanent deletion, restore, reset, and data import require explicit confirmation plus matching the target port/name.
  - Restore, reset, and import take an automatic snapshot (`io.portkit.snapshot-auto`, keeping the newest 3 per server) unless `keepCurrent` is explicitly `false`.
- **Why**: Prevents accidental irreversible loss of local developer databases.

## 7. Single Cross-Platform Signed `.portkit` Update Package

- **Decision**: Bundle React UI, Spring Boot monitor, and Java CLI updates into one signed `.portkit` archive (max 64 MiB) used by Windows, macOS, and Linux, while keeping OS installers only for Java runtime/launcher changes.
- **Why**: Faster, safer updates with signature verification and binary rollback, without rebuilding platform installers for routine features.

## 8. Windows PowerShell 5.1 & Unprivileged Account Support

- **Decision**:
  - `PortKit/build.ps1` works under both PowerShell 7 and Windows PowerShell 5.1 (avoiding false failures from Java diagnostic stderr).
  - `ProjectFoldersTest.java` isolates symlink checks so standard Windows accounts without symlink privileges skip only that case.
- **Why**: Contributors on default Windows setups can build and test without elevating permissions or switching shells.
