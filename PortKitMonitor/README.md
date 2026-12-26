# PortKit Monitor

### Sharing services across workspaces

Open **Workspaces** on a server and check each workspace that needs it. Dragging to another workspace also adds a link. Uncheck one workspace to unlink it, or drag to **Unassigned** to remove every link. A shared Kafka broker appears in both connection kits with the same port. The dashboard totals count the container once.

Each new link initially protects the server. **Stop all** releases the visible services for that workspace and stops only those no other workspace still needs. **Start all** reclaims them and starts stopped containers. For example, stopping Orders leaves Kafka running for Notifications. Stopping Notifications next stops Kafka too. These choices survive Monitor restarts. Clear filters first to include every workspace member.

PortKit uses these explicit workspace choices to track demand. It cannot identify which application owns a network connection. Individual server Stop, Restart, Drop and idle auto-stop still act on the whole container.

To test this with Docker, run the following from the repository root (use `mvn.cmd` on Windows). The opt-in test uses a temporary workspace file and a separate Kafka Compose project. It sends an order, stops the producer workspace, consumes the order from the same broker, then checks that the last workspace stop shuts down Kafka. It removes the test project and volume afterward. Kafka images may be downloaded or built.

```sh
mvn -f PortKitMonitor/pom.xml "-Dshared.kafka.docker.test=true" "-Dtest=SharedKafkaDockerTest" test
```

### Service usage statistics

In a workspace, expand a server and select **Metrics → Usage**. Choose 5 minutes, 15 minutes, 1 hour, 24 hours, 7 days or 30 days. Each server has its own estimated runtime, observed starts, last running sample, average and peak CPU and memory, and peak disk usage. These statistics measure container activity. They cannot tell how many requests an application made.

Monitor samples roughly every 10 seconds. A start counts when a stopped sample is followed by a running sample. Short restarts can be missed. Intervals over 20 seconds and gaps between Monitor sessions are excluded. Missing readings are excluded from averages. Disk includes storage retained while stopped.

Usage survives Monitor restarts. Each Docker container ID gets separate daily files in `usage-history/` under the Monitor data directory (working directory in development). Recreating a container starts fresh history. Continuous sampling uses about 5.2 MiB per container over 30 days. The summary uses a rolling cutoff and Monitor removes expired whole UTC days when sampling. Live graphs remain in memory for up to 24 hours.

For a guided walkthrough from the React form to the running Docker container, start with the [illustrated PortKit code tour](../README.md).

For end users, use the [offline installers](../installers/README.md). They include Java and the compiled dashboard. The instructions below cover standalone JARs and source builds.

The Spring Boot 3.5 application serves the bundled React 18 UI and the API on http://127.0.0.1:4781/. Runtime requirements are Java 21 and a running Docker engine with the Docker CLI and Compose v2 on PATH.

## Windows, macOS and Linux

PortKit detects the operating system from the Java runtime. The dashboard shows the monitor host and the exit dialog shows its launcher. Run from a writable folder. Use a local Docker engine in Linux container mode with Compose v2. Docker selects the native image for its engine. Image availability varies by architecture. SQL Server Developer requires linux/amd64 and explicit license acceptance. See the [service and console guide](../README.md#additional-services). Leave DOCKER_DEFAULT_PLATFORM unset for native selection.

On macOS or Linux, start from the PortKitMonitor folder.

```sh
sh start-monitor.sh
```

Use `sh start-monitor.sh --no-browser` on a headless machine. Open http://127.0.0.1:4781/ on the same machine. Linux uses xdg-open when available. On macOS you can also double-click **Start PortKit Monitor.command**. If the executable bit was lost during copying, run `chmod +x "Start PortKit Monitor.command"`. For a source build, run `npm --prefix ui ci`, `npm --prefix ui run build` and `mvn package` with JDK 21.

On Windows, double-click **Start PortKit Monitor.cmd**. It starts the packaged monitor in the background and opens the dashboard in your default browser. If the monitor is running, the launcher reuses it. To skip opening the browser, run `& '.\Start PortKit Monitor.cmd' --no-browser` from PowerShell. Check monitor.log for startup errors.

Select **Exit Monitor** in the dashboard header and confirm to shut down the backend. Closing a browser tab alone leaves the monitor running. Exiting pauses auto-stop and makes the CLI unavailable until restart. Docker containers keep their current state.

For a foreground session, run from PortKitMonitor in PowerShell.

```powershell
java -jar target/monitor-1.0.jar
```

Use Ctrl+C to exit a foreground session. Stop the running JAR before repackaging it on Windows. To build from source, use Node 18+ and npm for the React bundle, then Maven to test and package the backend with the UI.

```powershell
npm.cmd --prefix ui ci
npm.cmd --prefix ui run build
mvn.cmd package
```

Spring Boot validates requests, invokes Docker directly, schedules monitoring and provisions one isolated project per service and port under projects/. Java renders the Compose and connection templates from src/main/resources/templates. The React client in ui/src communicates only with the same-origin Spring API. The JAR runs independently of the separate PortKit CLI.

The [Java CLI](../PortKit/README.md) sends project commands to /api/project on this same server. Project manifests can include multiple services. The CLI and React UI share the Spring service catalog, validation, templates, provisioning and inventory. Keep the backend running for both clients.

## React UI architecture

[main.jsx](ui/src/main.jsx) mounts React and loads styles. [App.jsx](ui/src/App.jsx) composes the dashboard, routes dialog selections and switches to the closed screen on exit.

| Location | Responsibility |
| --- | --- |
| [api](ui/src/api) | http.js handles JSON requests, headers and errors. monitor.js defines named operations and endpoint paths. |
| [hooks](ui/src/hooks) | Coordinate inventory polling, server actions, kit previews, provisioning, client detection and shutdown. |
| [components](ui/src/components) | Render the header, inventory, individual rows, desktop clients, connection kits and shared dialog behavior. |
| [dialogs](ui/src/dialogs) | Compose setup, connection, live container logs, drop and exit workflows. |
| [servers.js](ui/src/servers.js) | Filter inventory, identify database services and parse environment settings. |
| [styles](ui/src/styles) | Base, dashboard, dialog and responsive styles load in that order. |

Run `npm.cmd --prefix ui test` from PortKitMonitor. The tests use Node's built-in test runner with mocked HTTP calls. Run the UI build before packaging the Spring Boot JAR to include frontend changes.

## Backend architecture

The [Java backend](src/main/java/local/portkit) keeps Application.java as the Spring Boot entry point. The dashboard and CLI follow the same path through the application.

| Package | Responsibility |
| --- | --- |
| [rest](src/main/java/local/portkit/rest) | Controllers bind requests, delegate to services and set HTTP status codes, response bodies and CLI headers. |
| [service](src/main/java/local/portkit/service) | Services validate projects, provision and manage servers, track idle time, render kits and coordinate desktop connections and shutdown. |
| [model](src/main/java/local/portkit/model) | Immutable records describe server requests, service types, drop confirmations and project results. |
| [integration](src/main/java/local/portkit/integration) | DockerClient invokes Docker and Compose. DesktopClients discovers and launches database applications and registers pgAdmin connections. |
| [config](src/main/java/local/portkit/config) | WebConfiguration applies local host, origin and request header checks. |
| [platform](src/main/java/local/portkit/platform) | HostPlatform detects the OS. DesktopApps resolves installed clients and builds launch commands. |
| [launcher](src/main/java/local/portkit/launcher) | MonitorLauncher starts or reuses the background process and opens the browser. |

For example, ProjectController receives a CLI kit request, ProjectService validates the manifest and calls Templates, then the controller maps ProjectResult to plain text and the X-PortKit-File header. The dashboard uses ServerController and ProvisioningService with the same Templates implementation.

Keep HTTP dependencies in rest and config. Cover request and response behavior in [controller tests](src/test/java/local/portkit/rest) and business rules in [service tests](src/test/java/local/portkit/service).

## Desktop database clients

Oracle Database Free uses the [gvenzl/oracle-free image](https://github.com/gvenzl/oci-oracle-free) with a named volume. The default port is 1521. In Oracle SQL Developer, choose New Connection, Basic, host 127.0.0.1, the port shown in Connect, and **Service name** FREEPDB1. Use the PORTKIT application credentials from the kit. The image generates a separate administrative password that may appear in container logs.

PortKit checks standard Windows SQL Developer folders including C:\sqldeveloper and C:\Oracle\sqldeveloper. For a ZIP installation elsewhere, set `$env:SQLDEVELOPER_HOME = 'C:\path\to\sqldeveloper'` in the shell used to start PortKit. The folder must contain sqldeveloper.exe. The button launches the client for manual setup. PostgreSQL connections in SQL Developer require the third-party PostgreSQL JDBC driver. pgAdmin is only shown for PostgreSQL and pgvector.

On macOS, PortKit searches /Applications and ~/Applications. On Linux, it checks standard installation locations and executable names on PATH, including pgadmin4, dbeaver, dbeaver-ce, dbvis and sqldeveloper. Set SQLDEVELOPER_HOME to the .app bundle on macOS or the folder containing sqldeveloper.sh on Linux for custom installations. A desktop session is required to open apps. For PostgreSQL or pgvector, choose **Download pgAdmin profile** on a healthy server, then import the JSON in pgAdmin under Tools → Import/Export Servers. The profile contains no password.

On Windows, open Connect for a PostgreSQL or pgvector server. PortKit checks Program Files for pgAdmin 4 and standard Program Files and local user locations for DBeaver and DbVisualizer. Use Check again after installation. The server must be healthy to launch a client. Run PortKit as your desktop user.

* On a standard Windows installation, open pgAdmin 4 once to initialize its desktop profile. Open in pgAdmin 4 uses pgAdmin's bundled tools to add a password-free registration under PortKit, reusing a matching registration. Refresh the tree, double-click PostgreSQL followed by your port, and enter the database password. Dropping a server leaves the saved registration in pgAdmin.
* DBeaver receives a temporary PostgreSQL connection. DbVisualizer opens for manual setup with Copy JDBC URL. Other clients can also use the copied JDBC URL if they support PostgreSQL.
* Copy password puts the development password on the system clipboard. No password is sent to the client on its command line. The generated connection kit works without a desktop client.

Select All servers, Running or Stopped to filter the dashboard. Search by project, server or port. New server opens the provisioning dialog. Choose a service, host port and framework, then click Start server to fetch the image and wait for health checks. The dialog shows the active registry, download progress and extracted layers. Cached images skip the download. For interrupted downloads, timeouts, rate limits and temporary registry failures, PortKit retries once using a release-pinned image from ghcr.io (Oracle) or mirror.gcr.io (other services). Authentication, verification and local failures stop with troubleshooting guidance. Older Compose versions may report only layer counts.

Connect opens a server’s connection kit even when it is stopped. Choose Spring Boot and select .properties or YAML (.yml). Copy or download one format and activate the portkit profile. Expand the Maven section for dependencies. Previewing a kit does not check readiness. Development passwords are fixed. Keep generated files private.

Stopped services reserve their port in the dashboard. Removing a stopped container through Docker Desktop releases its inventory entry. Reusing the same project path can reuse its retained volume.

The dashboard checks the active Docker context every 15 seconds. Use a trusted local Docker context. Any local user able to call the monitor API can operate its services. The monitor checks Compose project identifiers, service names and local port bindings. It supports existing PortKit stacks and the new managed label.

Stop disconnects clients and retains the container and volumes. Start reuses that container.

Drop removes only the selected container and releases its port. Check the project and port in the popup before confirming. Docker keeps the named data volume by default. To erase it permanently, select the deletion checkbox and type the port. Cancel or Escape closes the popup without making changes. Drop leaves portkit.json unchanged, so the next project-wide up can recreate the service. Remove its entry from a multi-service manifest if it should stay removed.

Auto-stop is opt-in per server. Choose 30 minutes, 1 hour, 4 hours or 8 hours. PortKit remembers the choice, and the countdown starts again after a stop or monitor restart. The browser can close. The monitor must keep running. The interval begins when monitoring a healthy service. Received bytes on eth interfaces or an established TCP connection to the service port reset the timer. This is a proxy for network use. Pools or unrelated traffic can prevent stopping. Internal jobs without clients may still be interrupted. Leave auto-stop off for those workloads. Linux network metrics are read with docker exec cat. Unavailable readings, failed checks, container restarts and gaps over 90 seconds reset the countdown.

Run `mvn.cmd test` for validation, simulated timer, targeting and kit tests. The Java tests run without Docker or Node.js.
