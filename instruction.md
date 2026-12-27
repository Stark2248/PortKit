# Working on PortKit

Use this guide to change, test, and package PortKit. Read [context.md](context.md) for the architecture, feature boundaries, and data model. The [illustrated walkthrough](README.md) follows a PostgreSQL request through the code.

## Documentation map

- Read [task.md](task.md) for implemented features, remaining checks and the proposed roadmap. Confirm the current branch before assuming a feature has shipped.
- Consult [architecture and storage](docs/ARCHITECTURE.md), [API contracts](docs/API_CONTRACTS.md) and [technical decisions](docs/DECISIONS.md) when changing behavior.
- Check the [tech stack](docs/TECH_STACK.md) and [coding standards](docs/CODING_STANDARDS.md) for dependencies, safety and testing. [IMPROVEMENTS.md](docs/IMPROVEMENTS.md) records an older review.
- Update the roadmap and relevant guides with each feature. Distinguish verified behavior from proposals.

## Start a session in OpenCode

Open the repository root, the directory containing this file and both Java projects. The tracked [AGENTS.md](AGENTS.md) points OpenCode to these guides. See [OpenCode project instructions](https://opencode.ai/docs/instructions/).

Start with these read-only checks. Compare their output with the [handoff snapshot](context.md#handoff-snapshot). Local files and the current branch take precedence over old version numbers in the docs.

```powershell
git status -sb
git log -3 --oneline
git diff --stat
git diff --cached --stat
```

Read existing edits in files you will touch. Preserve them and keep unrelated changes out of your commits. Follow the current request. For a design question, discuss trade-offs before implementing anything. At the end, report changed paths, tests run, skipped checks and remaining risks.

### GitHub workflow

- The remote is [Stark2248/PortKit](https://github.com/Stark2248/PortKit). Treat source and documentation as public. Keep machine-specific paths, private keys, local data, logs and generated credentials out of commits.
- Work on a focused branch when preparing a PR. Start from an up-to-date `main` after accounting for local changes. Stage explicit paths and inspect `git diff --cached`. Keep commits, pushes, PRs and releases within the user's requested scope.
- At the last check, `main` required one approval from its sole [code owner](.github/CODEOWNERS), `@Stark2248`, including for admins. New changes dismiss stale approvals. GitHub disallows self-approval, so PRs authored by `Stark2248` cannot satisfy this rule. Flag that conflict before submitting one. Preserve branch protection.
- [GitHub Actions CI](.github/workflows/ci.yml) runs on pull requests or manual dispatch. It builds and tests the code. Signing and distributing updates remain separate local operations.

## Run from source

Use the workspace root containing `PortKit/`, `PortKitMonitor/`, and `installers/`. Prefer PowerShell 7 on Windows. The local build fix also supports Windows PowerShell 5.1. Source builds need JDK 21, Maven and Node.js with npm. CI uses Node 22. Live services need a local Docker engine running Linux containers with Compose v2. Installed users get a bundled Java runtime and compiled UI.

Check the environment and build the CLI and monitor.

```powershell
java -version
mvn.cmd -version
node --version
docker info
docker compose version
npm.cmd --prefix PortKitMonitor/ui ci
./PortKit/build.ps1
npm.cmd --prefix PortKitMonitor/ui test
npm.cmd --prefix PortKitMonitor/ui run build
mvn.cmd -f PortKitMonitor/pom.xml package
```

Start the development monitor from its own directory so its relative project paths stay consistent. Check whether an installed monitor already owns port 4781 first. For UI-only testing, append `--server.port=14781` and browse to that port. The CLI expects 4781. A different HTTP port still sees the same Docker engine and existing servers.

```powershell
Set-Location PortKitMonitor
java -jar target/monitor-1.0.jar
```

Open [the local dashboard](http://127.0.0.1:4781/). In a second terminal at the workspace root, try a connection preview and a public registry search.

```powershell
./PortKit/portkit.cmd kit postgres --framework spring-boot-yml --project PortKit/example
./PortKit/portkit.cmd search nginx --official
```

Use Ctrl+C in the foreground terminal to stop the development monitor. On macOS or Linux use `sh PortKit/build.sh`, `npm`, `mvn`, and `sh PortKit/portkit`. See the [monitor guide](PortKitMonitor/README.md) and [CLI guide](PortKit/README.md) for platform-specific launchers.

## Make a change

1. Trace the existing workflow from the UI or CLI through the controller, service, and Docker integration. Use [the source map](context.md#source-map) to locate the relevant files.
2. Put shared validation, port selection, provisioning, and connection settings in Spring Boot. Keep controllers focused on HTTP and the CLI focused on arguments, prompts, and output.
3. Put dashboard requests in `ui/src/api/`, workflow state in hooks or the owning component, reusable views in components, and modal workflows in dialogs. Edit React sources and rebuild the bundle. The generated `static/app.js`, JARs, caches, and release files are build outputs.
4. Preserve existing project manifests, service IDs, Docker labels, and volume names. Check compatibility with stopped servers and prior installations when changing discovery or storage.
5. Add tests for the successful flow and its failure cases. Update the relevant README and [context.md](context.md) when behavior changes.

### Workspaces and resource management

Use `WorkspaceService.change` for workspace lifecycle operations. Check other workspace memberships before stopping shared containers. Test both stop orders, a Monitor restart and reclaiming an already running broker. Server-level controls and idle timers still act on the whole container.

Use `ResourceMonitor` for live graphs and `UsageStore` for persisted summaries. Verify rolling windows, sampling gaps and container isolation. The [roadmap](task.md#resource-management-roadmap) covers intelligent idle shutdown, memory reclamation, wake-up and pre-warming. The existing memory budget only alerts.

### Add a managed service

- Register the service ID, display name, and internal port in [ServiceCatalog.java](PortKitMonitor/src/main/java/local/portkit/service/ServiceCatalog.java).
- Follow an existing [template directory](PortKitMonitor/src/main/resources/templates). Include Compose JSON, a loopback port mapping, storage, a health check, and connection settings for the supported frameworks. Use `{{port}}` for the chosen host port. Spring Boot YAML is generated from properties.
- Check combined project kits for conflicting settings. Update the primary SQL database rule in `ProjectService` if applicable.
- Wire console discovery and lifecycle in `ServerConsoles` when needed. Test startup, reconnect, stop, restart, and drop. Verify that a companion never appears as a second server.
- For an image that works with its default command and one TCP port, try **Search Docker Hub → Run custom image** before adding a template.

## Protect local data

- Keep the monitor and published service ports on loopback. Preserve the host, origin, and `X-PortKit` checks in [WebConfiguration.java](PortKitMonitor/src/main/java/local/portkit/config/WebConfiguration.java).
- Pass Docker arguments separately and construct Compose data with a JSON serializer. Validate image names, ports, and tags on the backend. Keep credentials and raw Docker diagnostics out of errors and test reports.
- Recheck container identity and port before destructive operations. Preserve the separate confirmation for permanent volume deletion. Use disposable projects and test-owned storage. Never clean up unrelated containers or volumes.
- Keep private signing material outside the workspace. Avoid changing the running installation or publishing a release as a side effect of local development.

## Choose the right checks

| Change | Verification from the workspace root |
| --- | --- |
| UI or API client | `npm.cmd --prefix PortKitMonitor/ui test` then `npm.cmd --prefix PortKitMonitor/ui run build` |
| Backend | `mvn.cmd -f PortKitMonitor/pom.xml test` |
| CLI | `./PortKit/build.ps1` then `./PortKit/test.ps1` with a monitor running and port 6379 free for the test fixture |
| Staged build | `./installers/compile.ps1 -Offline` with dependencies cached. This builds the CLI, tests and builds React, and packages a fresh Maven copy. Run the CLI integration script separately. |
| Illustrations | On Windows, check source line ranges in [build-guide.ps1](docs/build-guide.ps1), then run `./docs/build-guide.ps1` to refresh the images and HTML guide. |

Live Docker tests are opt-in. Inspect the chosen test first. They can download images, start containers, and remove test resources. For the Nginx lifecycle test, use a disposable development environment.

```powershell
mvn.cmd -f PortKitMonitor/pom.xml "-Dcustom.docker.test=true" "-Dtest=CustomImageTest" test
```

For the [live Kafka test](PortKitMonitor/README.md#sharing-services-across-workspaces), use Docker with a disposable broker. On macOS and Linux use `mvn`.

```powershell
mvn.cmd -f PortKitMonitor/pom.xml "-Dshared.kafka.docker.test=true" "-Dtest=SharedKafkaDockerTest" test
```

Other switches include `search.docker.test`, `services.docker.test`, `metrics.docker.test`, `logs.docker.test`, and `port.docker.test`. Check [the test sources](PortKitMonitor/src/test/java/local/portkit/service) for prerequisites. Run `./PortKit/test.ps1 -DropOnly` after building the CLI for an offline confirmation check. For changes to snapshots, restore, export or import, review [the live database test](PortKit/test-live.sh) and run it on a disposable Linux test setup as described in CI. It replaces test data and removes test volumes.

### Windows troubleshooting

- If PowerShell reports `java : Property settings:`, check `Get-Command java,javac,jar` and inspect the local [build script](PortKit/build.ps1). Windows PowerShell 5.1 treats Java's diagnostic stream as an error under strict error handling. The local fallback reads the compiler's JDK settings directly. Keep actual compiler failures fatal.
- A normal Windows account may lack symbolic-link privileges. The local [folder test](PortKitMonitor/src/test/java/local/portkit/service/ProjectFoldersTest.java) isolates that case. Check Maven's Surefire reports before claiming every test ran. Avoid disabling the whole suite or elevating permissions to conceal a failure.

## Package a requested release

For React, Spring Boot or CLI changes, create one signed `.portkit` update for Windows, macOS and Linux. Changes to the bundled Java runtime, bootstrap, shortcuts or uninstaller require a [new installer](installers/README.md). GitHub CI runs checks. Signing and distribution happen separately.

### 1. Choose the code to ship

The script packages files from your working directory, including uncommitted edits. For a release from main, merge the reviewed change, wait for checks to pass and run these commands from the repository root in PowerShell 7. If the first command shows local edits, save them before switching branches.

```powershell
git status --short --branch
git switch main
git pull --ff-only origin main
git log -1 --oneline
```

### 2. Prepare the publisher machine

Use JDK 21, Maven and Node.js with npm. On a fresh checkout or after UI dependency changes, run `npm --prefix PortKitMonitor/ui ci` (use `npm.cmd` on Windows if PowerShell blocks npm). Check that `Test-Path "$HOME/.portkit-signing/release.pem"` returns True. Keep the matching private key outside Git.

### 3. Choose a version

Compare the latest distributed and installed versions with the highest local versions below. Pick a version above all of them, including test builds.

```powershell
Get-ChildItem installers/dist/PortKit-*.portkit | ForEach-Object {
    if ($_.BaseName -match '^PortKit-(\d+\.\d+\.\d+)$') { [version]$Matches[1] }
} | Sort-Object -Descending | Select-Object -First 5
```

### 4. Build and sign

If the highest version is 1.2.19, the next patch is 1.2.20. Replace the version and notes as needed. The script builds the CLI, tests and builds the dashboard, runs Maven tests, packages the monitor and signs the update. It refuses to overwrite an existing release. Add `-Offline` only when Maven dependencies are cached.

```powershell
pwsh -File ./installers/release.ps1 -Version 1.2.20 -Notes "Replace this with the changes users will see."
```

### 5. Test and distribute

Building leaves installed copies unchanged. In a disposable installed Monitor, open **Updates → Update from file**, select `installers/dist/PortKit-1.2.20.portkit` for this example, review the version and notes, then choose **Install and restart**. Verify the dashboard version, `portkit --version`, the change you made and retained project data. For rollback testing, adapt the fixed versions in a copy of [test-update.sh](installers/test-update.sh).

Share the tested file directly or copy it with its original name to the configured update folder for **Check for updates**. The optional `-PublishTo` flag copies the file during the build, before manual testing. See the [release guide](installers/README.md) for distribution details.
