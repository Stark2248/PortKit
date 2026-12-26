# PortKit: ranked improvements

> Historical review of `f7b31e0` (PortKit 1.2.15). Its findings and test counts describe that revision. Several proposals have since shipped in source, including snapshots, version selection and configurable idle timers. Use [task.md](../task.md) for current priorities.

## For the reviewing tool

Please review this proposal against the code before anyone implements it.

1. For each item in Part 1, confirm or reject the bug from the cited code.
2. For each item in Part 2, say whether the value and effort look right, and name any risk that is missing.
3. Suggest a different order if you disagree, with the reason.
4. Do not implement, commit or push during the review.

Rules any implementation must keep, from `instruction.md`: ports stay on loopback, host/origin/`X-PortKit` checks stay, existing manifests, service IDs, labels and volume names keep working, and deleting data keeps its separate confirmation.

## How this was checked

| Check | Result |
| --- | --- |
| Backend, CLI, templates, main UI flows, installer scripts | Read |
| UI tests | 24 of 24 pass (Node 26, macOS arm64) |
| UI production build | Succeeds, 200 KB of JavaScript |
| Maven tests, CLI build | **Not run.** The review machine has no JDK 21 |
| Anything needing Docker | **Not run.** Docker is not installed there |

Status labels: **Reproduced** was observed running. **From code** follows from reading the source. **Needs a live check** depends on Docker or image behaviour.

Effort: **S** is a contained change, **M** touches several files, **L** needs design first.

## Overall assessment

The core is solid: strict input validation, loopback-only ports, careful volume checks before deletion, signed updates with rollback, and readable error messages. The largest gaps are in three areas:

- **Data.** PortKit starts databases well but offers no way to snapshot, restore, reset or even list the data it keeps.
- **Flexibility.** Image versions are fixed, and custom images accept no environment variables or storage.
- **Project setup.** The public repository has no CI, license or downloadable release.

## Summary, in recommended order

| # | Item | Value | Effort | Type |
| --- | --- | --- | --- | --- |
| 1 | Release the port after "delete data" | High | S | Bug |
| 2 | Real MinIO health check | High | S | Bug |
| 3 | Stop timeouts and database grace periods | High | S | Bug |
| 4 | Make `localhost:4781` work | Medium | S | Bug |
| 5 | Recover containers stuck in `created` | Medium | S | Bug |
| 6 | Stable framework order | Low | S | Bug |
| 7 | CI on three operating systems, plus a license | High | S | Project |
| 8 | Data snapshots, restore and reset | Very high | L | Feature |
| 9 | Saved data view | High | M | Feature |
| 10 | Choose the service version | Very high | L | Feature |
| 11 | Environment variables and storage for custom images | Very high | L | Feature |
| 12 | CLI: `doctor`, `list`, `logs -f`, `--json`, monitor auto-start | High | M | Feature |
| 13 | Load a seed file | High | M | Feature |
| 14 | GitHub Releases and an online update check | High | M | Project |
| 15 | Group the dashboard by project | Medium | M | Feature |
| 16 | Remember auto-stop and allow other durations | Medium | S | Feature |
| 17 | Stable console ports | Medium | M | Feature |
| 18 | More connection kits | Medium | S | Feature |
| 19 | Portable Compose export | Medium | M | Feature |
| 20 | Connect Prometheus and Grafana | Medium | M | Feature |

---

## Part 1: Fix first

### 1. Release the port after "delete data"

**From code.** Creating PostgreSQL on 5432 makes `projects/postgres-5432/`. `PortAllocator.next()` skips any port whose folder exists, because a retained volume may still belong to it. `ServerService.drop()` removes the container and volume but never the folder, and nothing else in the source removes it.

**Effect.** Create PostgreSQL, then drop it *with* its data. The next automatic port is 5433, then 5434, and 5432 is never offered again. A failed first start leaves the same folder behind.

**Change.** After a verified volume deletion, remove that server's `portkit.json` and folder. Only do so when the folder is a direct child of the monitor's `projects/` directory, is not a symbolic link, and holds nothing but the expected manifest. Never touch CLI project folders.

**Done when.** Drop with deletion frees the port, drop that keeps data still reserves it, and a CLI project's manifest survives both.

### 2. Real MinIO health check

**From code.** `templates/minio/compose.json` uses `minio --version` as its health check. That succeeds whether or not the server is running, so MinIO reports healthy too early or while broken.

**Change.** Probe `/minio/health/ready`. **Needs a live check:** see which HTTP tool, if any, exists in the `chainguard/minio` image. If there is none, have the monitor probe the published port.

**Related.** The template uses `chainguard/minio:latest` and SQL Server uses `2022-latest`, so two machines can run different builds. Pin both.

**Done when.** A container whose MinIO server is not answering never shows as healthy.

### 3. Stop timeouts and database grace periods

**From code.** Two related problems:

- `DockerClient.call()` allows 30 seconds for everything except `restart`. Kafka's `stop_grace_period` is also 30 seconds, so a slow Kafka stop can report "timed out" although Docker finishes the job. In `drop()`, that error interrupts the sequence between stop and remove.
- Only Kafka and Redis set a grace period. Oracle, SQL Server, MySQL, MongoDB and Elasticsearch get Docker's default 10 seconds before being killed, which risks a slow recovery at next start.

**Change.** Give `stop` a timeout longer than the largest grace period, for example 90 seconds. Set `stop_grace_period` to 30–60 seconds on the database templates.

**Watch for.** Existing containers keep their old grace period until recreated. `drop()` and `action()` hold the `ServerService` lock while stopping, so check that the dashboard stays responsive.

### 4. Make `localhost:4781` work

**From code.** `WebConfiguration` accepts only the host `127.0.0.1:4781`. Someone who types `http://localhost:4781` gets a bare 403 with no explanation.

**Change.** Redirect `GET` requests for exactly `localhost:<port>` to the `127.0.0.1` address. Keep rejecting every other host, and keep rejecting writes. Do not add `localhost` to the allowed list, so the origin check stays simple.

**Done when.** A new filter test covers the redirect, a foreign host, and writes with a missing header or wrong origin. No test references this filter today.

### 5. Recover containers stuck in `created`

**From code.** When Docker cannot bind a port, the container can remain in the `created` state. `ServerService.action()` starts only `exited` containers, and `ServerRow.jsx` disables the button for anything not running or exited. Creating it again on that port is refused because a PortKit server already uses it. Drop is the only way out.

**Change.** Allow `start` for `created`, and `stop` for `restarting`. Include `created` in the Stopped filter.

### 6. Stable framework order

**Reproduced.** `ServiceCatalog.FRAMEWORKS` is a `Map.of(...)`, which has no fixed order. Six JVM runs gave five different orders. `SetupDialog.jsx` renders that order directly, so the dropdown can reshuffle after a monitor restart.

**Change.** Use an ordered map or a list of records.

### 7. CI and a license

**CI.** There is no workflow in the repository, although `.gitignore` already allows `.github/`. Add a GitHub Actions workflow that runs on pull requests:

- UI tests and build, `mvn test`, CLI build and `DropTest` on Windows, macOS and Linux.
- One Linux job with Docker for a small live test, starting with the existing opt-in tests.

The CLI integration test exists only as `test.ps1`. PowerShell 7 can run it on all three systems.

**License.** The repository is public but has no license, so others have no clear permission to use or contribute. **The repository owner must choose it.** Apache-2.0 and MIT are common choices.

**Also.** `npm audit` reports one moderate issue in `esbuild` 0.19.12. It concerns esbuild's development server, which PortKit does not use, so this is routine maintenance.

---

## Part 2: Features worth building

### 8. Data snapshots, restore and reset

**Why.** This is the feature most likely to make someone choose PortKit over a Compose file. Save a database before a risky migration, break it, and return to the saved state.

**First version.** `portkit snapshot postgres before-migration`, `portkit restore postgres before-migration`, `portkit reset postgres`, and matching dashboard actions. Stop the container, copy the volume to a new labelled volume, then restart. A stopped copy works the same way for every service.

**Watch for.**

- Do not put `io.portkit.managed=true` on snapshot volumes. `UninstallService.preview()` inspects every volume with that label and cancels cleanup if one does not match the expected name. Use a separate label and extend uninstall to list snapshots.
- Record the service and image version, and refuse to restore into a different major version.
- Restore and reset destroy current data. Use the same typed-port confirmation as Drop.
- Check free space first and show snapshot sizes.

### 9. Saved data view

**Why.** Drop keeps data by default, but the dashboard never shows it again. Disk use grows out of sight.

**First version.** List detached PortKit volumes with service, size and creation date, and offer **Recreate server** and **Delete**. `UninstallService` already finds and verifies these volumes, and `DockerMetrics` already reads sizes.

**Watch for.** A volume name holds only a hash of its project path, so the path cannot be recovered from it. Save the mapping in a monitor-side file. Avoid adding labels to existing volume definitions: **needs a live check**, but recent Compose versions may treat that as a changed volume and offer to recreate it, which would lose data.

Build this together with item 8, since they share inventory and confirmation code.

### 10. Choose the service version

**Why.** Local databases should match production. PostgreSQL is fixed at 16, MySQL at 8.4 and MongoDB at 8.0.

**First version.** A short tested list per service, starting with PostgreSQL, MySQL, MongoDB and Redis. Extend the manifest format to `postgres@17:5433`. Entries without a version keep today's image.

**Watch for.**

- Major versions cannot share a data folder. Store the version with the project and refuse a major change on an existing volume.
- PostgreSQL 18 images changed their recommended volume path. Check it before offering that version.
- `ImagePuller` maps each image to a pinned mirror digest, so every added version needs one.
- Redis and Kafka use locally built images whose tags must include the version.
- Older CLI versions reject the new syntax. Report that clearly.

### 11. Environment variables and storage for custom images

**Why.** Many useful images need at least one variable to start, so **Run custom image** currently suits only a narrow set.

**First version.** Environment variables, one named volume with a container path, and an optional command. Then allow custom services in `portkit.json` so the CLI and teammates can use them.

**Watch for.**

- `CustomImage.identify()`, `ServerService.drop()` and `UninstallService` all assume custom servers have no managed volume. Update all three together.
- Keep host folder mounts out of the first version. They expand what a local caller of the API can reach.
- Mask values that look like secrets in the UI, and never put them in errors or logs.
- Later, allow `ghcr.io` and `quay.io` through an explicit list. The current repository pattern deliberately blocks other registries.

### 12. A stronger CLI

| Addition | Reason |
| --- | --- |
| Monitor auto-start | Every command except help and version fails when the monitor is closed, even `kit`, which needs no Docker |
| `portkit doctor` | Check Docker, Compose, engine type, port 4781, disk space and version in one place |
| `portkit list` | Show all servers, not only the current project's |
| `portkit logs SERVICE -f` | `logs` prints the last 80 lines for the whole project and cannot follow |
| `--json` | Lets scripts and coding agents use the CLI reliably |

Start with `doctor` and `--json`. A small MCP server for coding agents could follow, using the same JSON output and leaving out deletion.

**Watch for.** Auto-start applies to installed copies only, and needs a clear message when Docker is not running. The CLI also hardcodes `1.2.2` twice, separately from `MonitorLauncher.BASE`, so the next base installer must update both.

### 13. Load a seed file

**Why.** An empty database is rarely enough to start work.

**First version.** `portkit seed postgres schema.sql`, sent through `docker exec -i` to the client inside the container. Support PostgreSQL, pgvector, MySQL and MongoDB first. Unlike image startup scripts, this also works on an existing database.

**Watch for.** `DockerClient` takes input as a single string, so large files need streaming. Stop on the first SQL error and report its line. With item 8, "reset and seed" becomes one repeatable step.

### 14. GitHub Releases and an online update check

**Why.** The repository has no releases, so a new user must build PortKit, and updates depend on a shared folder.

**First version.** Publish installers, checksums and signed `.portkit` files as GitHub Releases. Add an opt-in check that asks GitHub for the latest version, then uses the existing signature check before installing.

**Watch for.** Keep the signing key off shared CI unless the owner accepts that risk. A draft release signed on the publisher's machine is safer. Installers are unsigned and the macOS app is not notarized, so expect security warnings. A Homebrew or winget package can come later.

### 15. Group the dashboard by project

`portkit.json` already groups services, but the dashboard shows separate rows. Add collapsible project groups with **Start all**, **Stop all** and one combined connection kit. Rows already contain the project path in `dir`.

### 16. Remember auto-stop and allow other durations

Auto-stop is always one hour, and restarting the monitor silently clears it. Save the choice per server and offer 30 minutes, 1, 4 and 8 hours. After a restart, begin a full new interval so nothing stops unexpectedly. `ResourceAlerts` already shows a safe way to save settings.

### 17. Stable console ports

Docker can assign a new port to Kafka UI, RedisInsight, Kibana and other consoles on each restart, which breaks bookmarks. Choose the port once with `PortAllocator` and save it with the project. Existing servers would change when next recreated.

### 18. More connection kits

Add Python with SQLAlchemy (FastAPI, Flask), Prisma, Go and .NET. These are mostly templates, but each framework needs a file for every service, and `ServerServiceTest.allKitsAndBindings` checks the full set. Do item 6 first.

### 19. Portable Compose export

`portkit config` prints Compose settings, but Kafka and Redis use `portkit-local/...` images that exist only on a machine where PortKit built them. Add `portkit export` to write a file with public images, so CI and teammates without PortKit can run the same stack.

### 20. Connect Prometheus and Grafana

They start independently, so Grafana opens with no data. When both are in one project, add the data source automatically. Then offer one scrape target on the host, such as a Spring Boot application's `/actuator/prometheus`. Reaching the host from a container differs on Linux, so test all three systems.

---

## Needs a live check before work starts

- **MongoDB may report healthy too early.** On first start the image runs a temporary local server while creating the user. The health check connects to `127.0.0.1` without signing in, so it may pass during that phase, and Mongo Express could then start too soon. An authenticated check would settle it.
- **Background cost.** With the dashboard closed, the monitor still lists and inspects containers every 15 seconds and also reads statistics every 10. Measure CPU and battery use on a laptop before deciding whether to slow this down.

## Not recommended now

- **Replacing the Docker CLI with the Docker API.** A large rewrite with little visible benefit unless measurements show a problem.
- **Remote or team access to the monitor.** The security design depends on local use only.
- **Reformatting the whole codebase.** It would hide real changes in review. Apply a formatter only to files being edited, if at all.

## Suggested pull requests

| PR | Items | Reason |
| --- | --- | --- |
| 1 | 7 (CI) | Every later change gets checked on all three systems |
| 2 | 1, 2, 3, 5 | Server lifecycle fixes |
| 3 | 4, 6, 16 | Small dashboard improvements |
| 4 | 12, starting with `doctor` and `--json` | Useful alone and helps later testing |
| 5 | 8, 9 | Shared data design |
| 6 | 10, then 11 | Both change the manifest format, so design that once |

Use a branch and pull request for each. Items 13–15 and 17–20 can follow in any order, except that 14 is worth moving up if attracting users matters most.

## Decisions for the repository owner

1. Which license?
2. Is an opt-in online update check acceptable, given that PortKit currently has none?
3. Should the manifest stay a simple list, or become an object with a format version? Items 10 and 11 depend on this.
