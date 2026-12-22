# Working on PortKit

Use this guide to change, test, and package PortKit. Read [context.md](context.md) for the architecture, feature boundaries, and data model. The [illustrated walkthrough](README.md) follows a PostgreSQL request through the code.

## Run from source

Use the workspace root containing `PortKit/`, `PortKitMonitor/`, and `installers/`. The commands below use PowerShell 7 on Windows. Source builds need JDK 21, Maven, Node.js with npm, and a local Docker engine running Linux containers with Compose v2. Installed users get a bundled Java runtime and compiled UI.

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

Start the development monitor from its own directory so its relative project paths stay consistent. Check whether an installed monitor already owns port 4781 first. The foreground command uses that same port.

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

Other switches include `search.docker.test`, `services.docker.test`, `logs.docker.test`, and `port.docker.test`. Check [the test sources](PortKitMonitor/src/test/java/local/portkit/service) for prerequisites. Report skipped checks and unresolved failures separately from passing tests.

## Package a requested release

Follow [the release guide](installers/README.md). Check existing files in `installers/dist/` and choose a new increasing version. The example below assumes 1.2.15 is still the latest release.

```powershell
./installers/release.ps1 -Version 1.2.16 -Notes "Replace this with the changes users will see." -Offline
```

Run this only on the publisher machine with the matching signing key. Omit `-Offline` when Maven needs to fetch dependencies. Verify the signed file in a disposable installation. [test-update.sh](installers/test-update.sh) contains fixed version examples, so adapt a test copy to the intended versions. Check the active version, CLI, retained project data, and rollback. Building a file leaves installed copies unchanged.
