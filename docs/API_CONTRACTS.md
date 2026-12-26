# PortKit API Contracts

REST API exposed by the local Spring Boot monitor at `http://127.0.0.1:4781`. Derived from the 11 controllers under `PortKitMonitor/src/main/java/local/portkit/rest/`.

## Common Security & Error Rules

- **Base URL**: `http://127.0.0.1:4781` (or custom `--server.port`).
- **Required `Host` header**: `127.0.0.1:<port>`. `GET http://localhost:<port>...` redirects (`302`) to `127.0.0.1:<port>`.
- **Required `POST` headers**:
  - `Origin: http://127.0.0.1:<port>`
  - `X-PortKit: monitor`
- **Exception**: `GET /api/exports/{token}` uses a random single-use token instead of `X-PortKit` so browser downloads work.
- **Standard error body (JSON endpoints)**: `{ "error": "<message>" }` with status `400` (bad input), `409` (state/conflict), or `502` (upstream image search failure).
- **Text endpoints**: Return plain-text error messages.

## Monitor & Updates

| Method | Path | Body / Params | Response |
| --- | --- | --- | --- |
| `GET` | `/api/monitor/status` | — | Plain text monitor status |
| `POST` | `/api/monitor/exit` | `{ confirmed: boolean }` | `202` `{ stopping: true }` (`400` if unconfirmed, `409` if already stopping) |
| `GET` | `/api/updates/version` | — | Plain text active version |
| `GET` | `/api/updates` | — | `UpdateService.Check` |
| `POST` | `/api/updates/upload` | `application/octet-stream` | `UpdateService.Check` (max 64 MiB `.portkit` package) |
| `POST` | `/api/updates/apply` | `{ fingerprint, confirmed, fromUpload }` | `202` `{ restarting: true }` |

## Catalog, Servers & Provisioning

| Method | Path | Body / Params | Response |
| --- | --- | --- | --- |
| `GET` | `/api/catalog` | — | `Map<String, Object>` (16 managed services & options) |
| `GET` | `/api/servers` | — | JSON array of server rows |
| `GET` | `/api/servers/text` | `?dir=` | `text/plain` table for CLI |
| `GET` | `/api/servers/project` | `?dir=` | JSON array of rows for one project folder |
| `POST` | `/api/refresh` | — | Refreshed JSON array of server rows |
| `POST` | `/api/kit` | `ServerRequest` | Preview connection kit JSON |
| `POST` | `/api/kit/project` | `{ dir, framework }` | Combined project connection kit JSON |
| `POST` | `/api/servers` | `ServerRequest`, `?operation=<uuid>` | Provisioned server JSON |
| `GET` | `/api/servers/progress` | `?operation=<uuid>` | `PullProgress` |
| `POST` | `/api/images/start` | `CustomImageRequest`, `?operation=<uuid>` | Provisioned custom image JSON |
| `POST` | `/api/servers/{id}/drop` | `DropRequest` | Result JSON |
| `POST` | `/api/servers/{id}/{action}` | — | Result JSON (lifecycle actions) |
| `POST` | `/api/servers/{id}/auto-stop` | `{ minutes: Integer }` | Result JSON |

### Request Records

```java
ServerRequest(String service, Integer port, String framework, boolean acceptSqlServerEula)
CustomImageRequest(String repository, String tag, int containerPort, Integer port, boolean confirmed,
                   Map<String,String> environment, String volumeName, String volumePath, List<String> command)
DropRequest(boolean confirmed, String port, boolean deleteData, String typedPort)
```

## Snapshots, Volumes & Seeding

| Method | Path | Body / Params | Response |
| --- | --- | --- | --- |
| `GET` | `/api/volumes` | — | JSON volume inventory |
| `POST` | `/api/servers/{id}/snapshots` | `{ name: string }` | Snapshot JSON |
| `GET` | `/api/servers/{id}/snapshots/text` | — | `text/plain` snapshot names |
| `POST` | `/api/servers/{id}/restore` | `{ confirmed, snapshot, typedPort, keepCurrent? }` | Result JSON (`keepCurrent` defaults to `true`) |
| `POST` | `/api/servers/{id}/reset` | `{ confirmed, snapshot, typedPort, keepCurrent? }` | Result JSON (`keepCurrent` defaults to `true`) |
| `POST` | `/api/servers/{id}/seed` | `application/octet-stream` | `{ seeded: true }` |
| `POST` | `/api/volumes/{name}/recreate` | — | Result JSON |
| `POST` | `/api/volumes/{name}/delete` | `{ confirmed, typedName }` | Result JSON |

## Data Export & Import

| Method | Path | Body / Params | Response |
| --- | --- | --- | --- |
| `POST` | `/api/servers/{id}/export` | — | `TransferService.Export` (stops server, creates archive & token) |
| `GET` | `/api/exports/{token}` | — | `application/gzip` attachment download (single-use token) |
| `POST` | `/api/servers/{id}/import` | `application/octet-stream`, `?confirmed=&typedPort=&keepCurrent=true` | Result JSON |

## Projects (CLI Integration)

All endpoints produce `text/plain`. Responses from `/{action}` may include `X-PortKit-File`, `X-PortKit-Id`, and `X-PortKit-Port` headers.

| Method | Path | Form / Query Params | Response |
| --- | --- | --- | --- |
| `POST` | `/api/project/manifest` | `spec` (multi), `manifest`, `custom`, `scrape` | Updated `portkit.json` text |
| `POST` | `/api/project/{action}` | `directory`, `manifest`, `framework=env`, `service=""`, `acceptSqlServerEula=false` | Action output text |

## Image Search

| Method | Path | Body / Params | Response |
| --- | --- | --- | --- |
| `POST` | `/api/images/search` | `{ query: string, officialOnly: boolean }` | `List<ImageSearchService.Match>` |
| `POST` | `/api/images/search/text` | `?query=&officialOnly=false` | `text/plain` search results |

## Logs

| Method | Path | Body / Params | Response |
| --- | --- | --- | --- |
| `POST` | `/api/servers/{id}/logs` | — | `application/x-ndjson` stream (JSON batches; `{ "error": ... }` on failure) |
| `POST` | `/api/servers/{id}/logs/text` | `?follow=false` | `text/plain` stream (empty batch emits a NUL byte to detect disconnect) |

## Resource Monitoring & Alerts

| Method | Path | Body / Params | Response |
| --- | --- | --- | --- |
| `GET` | `/api/resources` | — | `ResourceMonitor.Overview` |
| `GET` | `/api/resources/{id}/history` | `?minutes=<int>` | `List<ResourceMonitor.Point>` (`id` can be `all`) |
| `GET` | `/api/resources/{id}/usage` | `?minutes=<int>` (5, 15, 60, 1440, 10080 or 43200) | Persisted `ServiceUsage` for one Docker container ID with observed and running milliseconds, starts, last running timestamp and resource summaries |
| `POST` | `/api/resources/{id}/alerts` | `ResourceAlerts.Settings` | Updated `ResourceMonitor.Overview` |

## Project Workspaces

| Method | Path | Body / Params | Response |
| --- | --- | --- | --- |
| `GET` | `/api/workspaces` | — | `List<WorkspaceService.Workspace>` |
| `POST` | `/api/workspaces` | `{ name, description?, color? }` | Created `Workspace` |
| `POST` | `/api/workspaces/{id}` | `{ name, description?, color? }` | Updated `Workspace` |
| `POST` | `/api/workspaces/{id}/delete` | `{}` | `{ deleted: true }` (other links and Docker data are kept) |
| `POST` | `/api/workspaces/assign` | `{ serverId, workspaceId, remove? }` | Updated workspaces. Adds a link by default. Use `remove: true` to unlink one workspace or a null workspace ID to unlink all. |
| `POST` | `/api/workspaces/{id}/lifecycle` | `{ action, serverIds }` | `{ keptRunning, failed }` lists server IDs. Start reclaims members, stop adds them to `releasedIds` and respects other workspaces. |
| `POST` | `/api/workspaces/{id}/kit` | `{ framework }` | Combined connection kit JSON for managed servers in workspace |

## Service Helpers (Clients, Kafka UI, LocalStack)

| Method | Path | Body / Params | Response |
| --- | --- | --- | --- |
| `GET` | `/api/clients` | `?service=postgres` | `Map<String, String>` detected desktop clients |
| `POST` | `/api/servers/{id}/pgadmin-profile` | — | `Map<String, Object>` |
| `POST` | `/api/servers/{id}/open/{client}` | — | `{ message: string }` |
| `GET` | `/api/servers/{id}/kafka-ui` | — | `KafkaUiService.Status` |
| `POST` | `/api/servers/{id}/kafka-ui/start` | — | `KafkaUiService.Status` |
| `POST` | `/api/servers/{id}/kafka-ui/stop` | — | `KafkaUiService.Status` |
| `POST` | `/api/servers/{id}/localstack/resources` | — | `Map<String, List<String>>` |
