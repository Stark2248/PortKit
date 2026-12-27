# PortKit

PortKit starts and manages local Docker services for development. Use the browser dashboard or Java CLI to choose a service, allocate a port, generate connection settings, and inspect logs. The dashboard also supports custom Docker Hub images, live resource graphs, and memory alerts.

| Goal | Guide |
| --- | --- |
| Check feature status and planned work | [Roadmap and handoff](task.md) |
| Share a service or inspect usage | [Workspace controls](PortKitMonitor/README.md#sharing-services-across-workspaces) and [30-day statistics](PortKitMonitor/README.md#service-usage-statistics) |
| Build and run from source | [Developer instructions](instruction.md) |
| Understand the architecture | [Project context](context.md) |
| Use the dashboard or terminal | [Monitor](PortKitMonitor/README.md) · [CLI](PortKit/README.md) |
| Package or update the app | [Installers and releases](installers/README.md) |

The CLI, Spring Boot monitor, React UI, and packaging scripts share this repository. Keep the folders together when cloning. Installer binaries and signed updates are built separately.

## Code tour

**Start here if you inherited the code or built it feature by feature.** Follow one example through the app, then use the file links to explore it in your editor. The highlighted lines in each image come directly from the source tree. The [illustrated HTML edition](PortKit-guide.html) also lets you expand and copy the code.

## Resource graphs and alerts

Select **Metrics** on any server for CPU, memory and disk graphs. Select **Alert settings** to set a warning, a critical threshold, or both. To set one budget across all running PortKit servers, open **Metrics & budget → Memory budget** above the server list. Switch to GiB, enter a warning such as 6 and a budget such as 8, choose the delay, then select **Save alerts**. These example values are optional. Empty fields disable that threshold.

- CPU and memory update about every ten seconds. 100% CPU represents one core. The combined totals include running companion containers, regardless of the dashboard filter. An incomplete sample displays a dash instead of an artificially low total.
- Disk scans run about every five minutes. They count container writable layers and attached Docker volumes, including stopped servers. The total counts shared volumes once. Image layers, build cache, host files and detached volumes are outside this measurement.
- A delay requires sustained readings at or above the threshold. Choose **First reading** for immediate alerts at the next sample. Disk alerts with a delay need another scan. Alerts clear when usage falls 5% below the threshold. PortKit leaves servers running.
- **History** shows recent events. Global history covers all servers. The monitor saves settings and the latest 200 events locally. A server rule follows its container through stops and restarts. A replacement container gets new settings. Graph history covers up to 24 hours and starts over when the monitor restarts.
- Collection continues while the monitor runs, even with the dashboard closed. Desktop alerts require browser permission and an open dashboard tab with notifications enabled. Dashboard alerts work without that permission.

## Versions, snapshots and saved data

Choose a version for PostgreSQL (16 or 17), MySQL (8.4 or 8.0) and MongoDB (8.0 or 7.0) in **New server**, or write `postgres@17` with the CLI. Each version has its own data volume. PortKit refuses to switch versions in a project that already has data, because the database files are not compatible.

Select **Data** on a server to:

- **Take a snapshot.** PortKit stops the server, copies its volume and starts it again. It checks free space first.
- **Restore or reset.** This permanently replaces the current data, so you have to type the port. A snapshot can only be restored to the version it came from. PortKit first copies the current data to an automatic snapshot and keeps the last three per server, so you can undo a mistake. Clear the checkbox to skip the copy.
- **Load a seed file.** Run a `.sql` file in PostgreSQL, pgvector or MySQL, or a `.js` file in MongoDB. An error names the line. Statements before it may already be applied.

**Saved data** above the server list shows snapshots and the volumes of dropped servers with their size. Recreate a server from its volume, or type the name to delete it permanently. Snapshots are ordinary Docker volumes on this computer. They are no substitute for a backup elsewhere.

**Move data to another computer.** In **Data**, select **Export** to save everything in the volume to one file. On the other computer, create a server of the same service and version, then choose the file and select **Import**. PortKit checks the whole file before it stops the server, and keeps the current data as an automatic snapshot. The file is not encrypted, so store it somewhere private. PostgreSQL, Oracle and SQL Server files only work on the same processor type, for example not from an Apple silicon Mac to an Intel PC. For that, use the database's own dump tool and load the `.sql` file as a seed file.

Servers that share a project folder appear under one heading with **Start all**, **Stop all** and a combined connection kit.

## Find a Docker image

Open **New server → Search Docker Hub**. Enter a repository name such as `postgres` or `grafana/grafana` without a version tag. Select **Docker Official Images only** to narrow the results. Search sends the name to Docker Hub through the local Docker engine when you submit it.

[ImageSearchService](PortKitMonitor/src/main/java/local/portkit/service/ImageSearchService.java) uses [Docker search](https://docs.docker.com/reference/cli/docker/search/) and compares each result with the base image in PortKit's service templates. **Set up** opens the matching form with PortKit's configured image version. **Run custom image** lets you use a Docker Hub repository without a template. Search alone never pulls or runs images.

### Start Nginx without a template

1. Search for `nginx`, check the publisher and select **Run custom image** on the Docker Official Image.
2. Choose a tag such as `alpine` or keep `latest`. PortKit uses a locally cached tag when available.
3. Keep container port **80** and enter host port **8080** or leave it blank for automatic allocation. Select **Start server**.
4. Open **Connect** for the assigned address and a downloadable environment file. With host port 8080, browse to `http://127.0.0.1:8080/`. Only use the browser link for HTTP servers.

[CustomImage](PortKitMonitor/src/main/java/local/portkit/service/CustomImage.java) builds a single-service Compose configuration with one localhost TCP binding. Open **Variables, storage and command** in the form to add environment variables, one named data volume or a different command. PortKit adds no host mounts. A running container can take time to start listening. If it exits, check **Logs**. Use a template for preconfigured credentials or framework settings.

The dashboard discovers custom servers through Docker labels. Stop, start, restart, logs and drop work after reopening PortKit. Auto-stop is unavailable because arbitrary images may lack the network inspection tools. Stop and restart preserve the container. Drop removes its writable layer and keeps the named volume unless you choose to delete it. Anonymous volumes declared by an image can remain detached in Docker. The CLI can start one too, with `portkit up custom:8080 --custom nginx.json`. See the [CLI reference](PortKit/README.md#custom-images).

## Additional services

Choose **New server**, leave the port blank for automatic allocation and select a connection kit. After startup, choose **Connect** to see the console or client options. The [CLI reference](PortKit/README.md) lists the same service IDs.

| Service ID | Default port | Connect and local defaults |
| --- | --- | --- |
| mongodb | 27017 | Mongo Express with app / LocalDev42 |
| mysql | 3306 | phpMyAdmin with app / LocalDev42 for the app database |
| rabbitmq | 5672 | RabbitMQ Management with app / LocalDev42 |
| elasticsearch | 9200 | Kibana for a single local node with security disabled |
| minio | 9000 | MinIO Console with portkit / PortKitLocal42 |
| keycloak | 8080 | Admin console with admin / LocalDev42 and the master realm |
| mailpit | 1025 | SMTP capture with a browser inbox |
| localstack | 4566 | View S3 buckets, SQS queues, SNS topics and DynamoDB tables in us-east-1 |
| sqlserver | 1433 | SQL Server 2022 Developer with desktop clients and the master database |
| prometheus | 9090 | Prometheus query interface |
| grafana | 3000 | Grafana with admin / LocalDev42 on first login |

Use these defaults only on a trusted development machine. Docker publishes ports on 127.0.0.1. Mongo Express, phpMyAdmin and Kibana each run in a companion container. [ServerConsoles](PortKitMonitor/src/main/java/local/portkit/service/ServerConsoles.java) matches the console to its server by Compose project and working directory. Both containers share one dashboard row and start, stop, restart and drop together. PortKit keeps the same console port for a project where it can.

LocalStack Community 4.14.0 uses test credentials and no Docker socket. Use the generated endpoint with your SDK or CLI to change resources. Treat these resources as disposable. When one project contains both, Grafana starts with that Prometheus server as its data source. Add `--scrape 127.0.0.1:8080` to `portkit up` to collect `/actuator/prometheus` from your own application. Spring settings prefixed with `portkit.` need to be read by your application.

SQL Server requires a Linux x86-64 Docker engine and your explicit acceptance of [Microsoft's license terms](https://learn.microsoft.com/sql/linux/quickstart-install-connect-docker). Its local connection kit trusts the development certificate.

## 1. The big picture

PortKit lets you ask for a local service and get connection settings your own project can use. Suppose you want PostgreSQL on **15440** with a Spring Boot YAML file. Three different ports matter.

| Port | Who listens | Who connects |
| --- | --- | --- |
| 4781 | PortKit Monitor on your computer | Dashboard and PortKit CLI |
| 15440 | Port published by Docker on your computer | Your Spring Boot application, pgAdmin or DBeaver |
| 5432 | PostgreSQL inside its container | Docker forwards traffic here from 15440 |

**Your application connects directly to PostgreSQL.** Once Docker has started the database, closing the browser or exiting PortKit leaves the database running. Features like auto-stop and CLI commands need the monitor process.

```text
React dashboard  ── JSON ─────┐
                              ├─► Spring Boot on 127.0.0.1:4781
Java CLI ── form or JSON ─────┘           │
                                         ├─► Templates ─► connection kit
                                         └─► Docker CLI + Compose ─► container
                                                                        │
Your Spring Boot app ─► 127.0.0.1:15440 ─► PostgreSQL :5432 ─────► named volume
```

### Where to look

| Folder | Responsibility | Open first |
| --- | --- | --- |
| [PortKitMonitor/ui/src](PortKitMonitor/ui/src) | React components draw the screen. Hooks handle state and asynchronous work. The API module sends requests. | [App.jsx](PortKitMonitor/ui/src/App.jsx) |
| [rest](PortKitMonitor/src/main/java/local/portkit/rest) | Controllers receive HTTP requests, extract inputs and send responses. | [ServerController.java](PortKitMonitor/src/main/java/local/portkit/rest/ServerController.java) |
| [model](PortKitMonitor/src/main/java/local/portkit/model) | Java records describe the data passed between layers. | [ServerRequest.java](PortKitMonitor/src/main/java/local/portkit/model/ServerRequest.java) |
| [service](PortKitMonitor/src/main/java/local/portkit/service) | Services decide which inputs are valid, what to create and how to monitor it. | [ProvisioningService.java](PortKitMonitor/src/main/java/local/portkit/service/ProvisioningService.java) |
| [integration](PortKitMonitor/src/main/java/local/portkit/integration) and [platform](PortKitMonitor/src/main/java/local/portkit/platform) | Launch Docker and desktop programs, accounting for OS differences. | [DockerClient.java](PortKitMonitor/src/main/java/local/portkit/integration/DockerClient.java) |
| [PortKit/src](PortKit/src) | Terminal commands, file reading, prompts and exports. | [PortKit.java](PortKit/src/PortKit.java) |
| [installers](installers) | Build installers, bundle the Java runtime and sign feature updates. | [Release guide](installers/README.md) |

If you only have ten minutes, read sections 3–5. For a practical exercise, try the CLI walkthrough in section 6.

## 2. What starts when you open PortKit

The installed shortcut runs [monitor.cmd](installers/monitor.cmd) on Windows or [monitor.sh](installers/monitor.sh) on macOS and Linux. It checks Docker and Compose, then starts the bundled Java runtime. An installed user needs Docker with Compose v2. Node.js, npm, Maven and a JDK are development tools.

![Application.java routes launcher mode separately from the normal Spring Boot startup.](docs/code/01-start.png)

In [Application.main](PortKitMonitor/src/main/java/local/portkit/Application.java#L12), line 21 selects launcher mode. [MonitorLauncher.launch](PortKitMonitor/src/main/java/local/portkit/launcher/MonitorLauncher.java#L112) checks whether a monitor is already listening. If needed, it starts another Java process in the data folder. That process reaches line 25 and starts Spring Boot. Other entry points handle uninstall and update activation.

Spring discovers classes marked `@RestController` and `@Service`. When it creates a controller, it supplies the services listed in that controller's constructor. This is **constructor injection**. To see it in practice, compare the fields and constructor in [ServerController](PortKitMonitor/src/main/java/local/portkit/rest/ServerController.java#L14).

The [UI build](PortKitMonitor/ui/package.json) uses esbuild to turn React into static JavaScript and CSS. Maven packages these files and [index.html](PortKitMonitor/src/main/resources/static/index.html) inside the monitor JAR. Spring serves them at [the local dashboard](http://127.0.0.1:4781/). The browser runs the React code. No separate Node server starts.

## 3. Follow the New server button

Open [main.jsx](PortKitMonitor/ui/src/main.jsx), then [App.jsx](PortKitMonitor/ui/src/App.jsx). The first file mounts React on the page. The second keeps track of which dialog should be visible. Clicking **New server** selects the setup dialog. [SetupDialog.jsx](PortKitMonitor/ui/src/dialogs/SetupDialog.jsx) draws the fields, and [useServerSetup.js](PortKitMonitor/ui/src/hooks/useServerSetup.js) remembers their values.

**Host port is optional.** Leave it blank to preview an automatic choice. [PortAllocator](PortKitMonitor/src/main/java/local/portkit/service/PortAllocator.java) starts at the service default, then looks for the next available localhost port. It skips ports held by running or stopped PortKit servers and existing dashboard project folders that could still have saved data. Enter a specific port to request it explicitly. PortKit reports a conflict if it is occupied.

With PostgreSQL, port 15440 and Spring Boot YAML selected, the request looks like this.

```json
{
  "service": "postgres",
  "port": 15440,
  "framework": "spring-boot-yml"
}
```

The form has two different jobs. Changing a field waits about 180 milliseconds before requesting a **preview**. Clicking **Start server** submits a **creation request**. The preview does not reserve the port. PortKit checks availability again when you click Start server. Use the final connection kit if the port changes.

![The React submission handler waits for createServer, stores the returned kit and refreshes the list.](docs/code/02-react.png)

Read [lines 42–60](PortKitMonitor/ui/src/hooks/useServerSetup.js#L42) in order. `preventDefault()` keeps the browser on the current page. `setBusy(true)` lets the dialog disable controls. `await` pauses this function while the server works. The returned kit becomes React state, and `onChange()` asks the dashboard to refresh. The `finally` block clears the busy state after either success or failure.

[monitor.js](PortKitMonitor/ui/src/api/monitor.js) maps function names to URLs. [http.js](PortKitMonitor/ui/src/api/http.js) adds the `/api/` prefix, serializes JSON, sends the request and turns an error response into a JavaScript exception.

![ServerController maps the create and preview routes to two different methods.](docs/code/03-controller.png)

In [ServerController.java](PortKitMonitor/src/main/java/local/portkit/rest/ServerController.java#L40), the class-level prefix `/api` combines with `@PostMapping("/servers")`. Spring turns the JSON body into a [ServerRequest](PortKitMonitor/src/main/java/local/portkit/model/ServerRequest.java). Line 42 delegates creation to the service. The dashboard polls `GET /api/servers/progress?operation=<uuid>` during that request. Line 52 starts a custom image. Line 57 delegates preview to the template path.

> **Try this safely.** Open your browser's developer tools, choose Network, then open New server and change the port. Inspect the request ending in `/api/kit`. Compare the request body with the example and find `file` and `text` in the response. Close the dialog without pressing Start server.

## 4. How PostgreSQL starts

[ServiceCatalog.java](PortKitMonitor/src/main/java/local/portkit/service/ServiceCatalog.java) defines the supported services, default ports and frameworks. It rejects an unknown service or framework and ports outside 1–65535. [ProvisioningService.create](PortKitMonitor/src/main/java/local/portkit/service/ProvisioningService.java#L55) then creates or checks a project description.

For this example, the monitor writes `projects/postgres-15440/portkit.json` relative to its working directory. Its contents are `["postgres:15440"]`. This small file records what to run. Since it is written before Docker starts, its presence alone cannot tell you whether setup succeeded.

![ProvisioningService checks a local port and invokes Docker Compose.](docs/code/04-provision.png)

[ProvisioningService.provisioning](PortKitMonitor/src/main/java/local/portkit/service/ProvisioningService.java#L95) allows one creation request at a time. It refreshes the Docker inventory and checks for conflicting PortKit servers. Line 122 briefly opens a socket on the requested port to catch conflicts with other programs. The socket closes before Compose starts. Another process could still take the port in between.

Line 126 contains two separate calls. Read the inner one first.

1. `Templates.compose(requests,json)` renders and combines the service definitions.
2. `docker.compose(dir, ..., "up", listener)` runs those definitions in the project directory.

![PostgreSQL Compose template with the host port placeholder, container port and data volume.](docs/code/05-postgres.png)

In the [PostgreSQL template](PortKitMonitor/src/main/resources/templates/postgres/compose.json#L7), the port placeholder becomes `127.0.0.1:15440:5432`. Read the three parts as host address, host port and container port. Line 12 attaches a named Docker volume to PostgreSQL's storage directory. That volume holds the database files.

![DockerClient builds a Compose command and passes its configuration over standard input.](docs/code/06-docker.png)

[DockerClient.compose](PortKitMonitor/src/main/java/local/portkit/integration/DockerClient.java#L38) supplies a project name through `-p`. The pair `-f -` tells Compose to read the configuration from standard input. [execute](PortKitMonitor/src/main/java/local/portkit/integration/DockerClient.java#L91) starts the Docker executable with Java's `ProcessBuilder` and writes the generated JSON to the process. This explains why you may find a manifest but no generated compose.yml.

[ImagePuller](PortKitMonitor/src/main/java/local/portkit/integration/ImagePuller.java) reuses local images. When a Docker Hub download is interrupted, it retries once using a digest pinned at release time on GHCR for Oracle or the Google mirror for the other services. The pinned copy may differ from a newer Docker Hub tag. Refresh the digests when updating templates. [PullProgress](PortKitMonitor/src/main/java/local/portkit/integration/PullProgress.java) translates Docker events into byte counts and layer counts for [ProvisionProgress](PortKitMonitor/ui/src/components/ProvisionProgress.jsx). The CLI uses the same download and recovery logic.

The `up` branch starts containers in the background and waits for readiness. On success PortKit refreshes the inventory and returns the kit. A failed startup can leave a manifest or a container behind. Refresh the dashboard and check logs before trying again.

### Why two PostgreSQL instances can coexist

Both containers can use 5432 internally. Their host ports must be different. PortKit also uses the project's resolved directory to derive a Compose project name in [DockerClient.project](PortKitMonitor/src/main/java/local/portkit/integration/DockerClient.java#L16). Named volumes belong to that project. Moving a CLI project or changing its directory can therefore point Compose at a different volume even when the manifest looks identical.

## 5. How the connection kit reaches your application

[Templates.render](PortKitMonitor/src/main/java/local/portkit/service/Templates.java#L23) loads files from [resources/templates](PortKitMonitor/src/main/resources/templates) and substitutes the chosen port. PostgreSQL and pgvector share client settings. The Docker image and database features can still differ.

![Templates.java creates nested YAML settings from Spring property keys.](docs/code/07-yaml.png)

Read [Templates.yaml](PortKitMonitor/src/main/java/local/portkit/service/Templates.java#L76) alongside the [Spring properties template](PortKitMonitor/src/main/resources/templates/postgres/spring-boot.txt). The method generates the properties first, splits each setting at the first equals sign and passes it to `insert`. That method splits dotted names into nested keys. SnakeYAML serializes the result.

For example, `spring.datasource.url` becomes this part of `application-portkit.yml`.

```yaml
spring:
  datasource:
    url: jdbc:postgresql://127.0.0.1:15440/app
```

This excerpt omits credentials. Use the full downloaded kit, include the required dependencies listed in its comments and activate the `portkit` Spring profile. The generated settings use local development credentials. Keep exported files out of version control. The loopback URL assumes the consuming application runs on the same host.

**Connect** opens the setup dialog for an existing row. [useDesktopClients.js](PortKitMonitor/ui/src/hooks/useDesktopClients.js) requests the environment kit and detected apps. [DatabaseClientService](PortKitMonitor/src/main/java/local/portkit/service/DatabaseClientService.java) checks that the selected container is running and healthy before opening a client. [DesktopApps](PortKitMonitor/src/main/java/local/portkit/platform/DesktopApps.java) finds installed programs and [DesktopClients](PortKitMonitor/src/main/java/local/portkit/integration/DesktopClients.java) launches them. DBeaver can receive connection parameters. Other apps may need manual setup. The pgAdmin export contains no password.

### Browse and edit Redis keys

Create a Redis server, select **Connect → Open RedisInsight**, then review the terms on first use. After acceptance, RedisInsight loads the connection named **PortKit Redis** followed by your host port. Use the browser to view and edit keys or the built-in CLI to run commands. Changes apply directly to that Redis instance.

The [Redis template](PortKitMonitor/src/main/resources/templates/redis/compose.json) publishes your chosen Redis port and assigns RedisInsight a free localhost port. The [combined image](PortKitMonitor/src/main/resources/templates/redis/Dockerfile) runs both programs together. Docker BuildKit builds it once, using the Redis and RedisInsight images. The dashboard shows download progress for uncached images. [ServerService](PortKitMonitor/src/main/java/local/portkit/service/ServerService.java) checks the health and the local port binding before exposing the link to [RedisInsight.jsx](PortKitMonitor/ui/src/components/RedisInsight.jsx).

Stopping Redis also stops RedisInsight. Your Redis keys use the named Redis volume. RedisInsight settings and history stay in the container and can be lost when you drop or replace it, even if you keep the Redis data. Older Redis containers keep their existing connection kit. The bundled UI is available on newly created Redis servers.

### Manage a local Kafka broker

Create a Kafka server, then select **Connect → Open Kafka UI**. [Kafbat UI](https://ui.docs.kafbat.io/overview/getting-started) can create and delete topics, publish messages and inspect consumer groups. Writes affect the selected broker. The UI uses an automatically assigned loopback port without a login. Use it only on a trusted development machine.

On first setup, [ImagePuller](PortKitMonitor/src/main/java/local/portkit/integration/ImagePuller.java) downloads missing Kafka and Kafbat images and reports progress for each. Docker BuildKit uses the [Dockerfile](PortKitMonitor/src/main/resources/templates/kafka/Dockerfile) to build a reusable local image. The two programs run together in one container, with Kafbat connecting to `kafka:29092`. Applications still use the port in the connection kit. Closing the tab leaves both programs running. Stopping Kafka stops both.

[KafkaUiService](PortKitMonitor/src/main/java/local/portkit/service/KafkaUiService.java) checks the selected broker and returns the local UI address to [KafkaUi.jsx](PortKitMonitor/ui/src/components/KafkaUi.jsx). Existing standalone Kafka containers keep their original layout. For these brokers, use **Start Kafka UI** in Connect. Stop and restart an old read-only UI once to enable writes. Installing the update alone does not replace existing containers.

## 6. Follow a CLI command

Start with the existing [demo manifest](PortKit/demo/portkit.json). It asks for pgvector on port 15432. With the monitor running, use PowerShell from the workspace root. These commands read the manifest and print configuration. They do not start a container or save a file.

```powershell
Get-Content .\PortKit\demo\portkit.json
.\PortKit\portkit.cmd kit --project .\PortKit\demo --framework spring-boot-yml
```

If you use the installed CLI, substitute `portkit` for `.\PortKit\portkit.cmd`. From a source checkout, the wrapper needs the CLI JAR built first. Look for `jdbc:postgresql://127.0.0.1:15432/app`. The port came from the manifest. The JDBC prefix and database name came from the PostgreSQL template. A stopped database can still have a valid kit.

![PortKit.java builds an HTTP request with the local origin and PortKit header.](docs/code/08-cli.png)

Follow this call stack in your editor.

1. [PortKit.run](PortKit/src/PortKit.java#L107) parses command arguments, resolves the project directory and reads the manifest. `post` builds form fields and `send` calls the local backend. The CLI can print help and its version without a running backend.
2. [ProjectController.run](PortKitMonitor/src/main/java/local/portkit/rest/ProjectController.java#L21) receives `POST /api/project/kit`. It passes the action, directory, manifest, framework and optional service filter into the project service.
3. [ProjectService.run](PortKitMonitor/src/main/java/local/portkit/service/ProjectService.java#L75) checks the manifest and returns early for `kit`. Set a breakpoint at the `if(action.equals("kit"))` branch. Inspect `requests` and step into `Templates.kit`. You will see the same generator used by React.
4. The controller returns plain text and an `X-PortKit-File` header. Without `--save`, the CLI prints the response. With it, [save](PortKit/src/PortKit.java#L91) writes a new file in the project directory and refuses to overwrite an existing one.

### What changes when you run up?

For a new CLI project, `up` with service names asks `/api/project/manifest` to validate the list before saving it. A manifest can contain several different services, as in [the example](PortKit/example/portkit.json). [ProjectService.parse](PortKitMonitor/src/main/java/local/portkit/service/ProjectService.java#L26) rejects repeated services, port collisions and multiple primary SQL databases in one project. For two PostgreSQL instances, use separate directories and different host ports.

For a new project, `portkit up redis` saves a concrete port such as `redis:6380` when 6379 is busy. Repeating the command uses that saved port. Both paths call `ProvisioningService.start` with different values for `allowExisting`. The flag lets the CLI reconcile an existing server in that same project. The dashboard's New server action rejects a port already associated with a PortKit row, even if the row is stopped.

## 7. How the dashboard knows what is running

There are two refresh loops. [useServers.js](PortKitMonitor/ui/src/hooks/useServers.js) requests rows every **6 seconds** while the dashboard is open. The backend's [scheduled poll](PortKitMonitor/src/main/java/local/portkit/service/ServerService.java#L132) waits **15 seconds** after each cycle before starting the next one. A normal list request can use the last snapshot. **Refresh** explicitly asks the backend to inspect Docker again.

[ServerService.list](PortKitMonitor/src/main/java/local/portkit/service/ServerService.java#L64) asks Docker for container IDs, including stopped containers. It inspects their JSON. [identify](PortKitMonitor/src/main/java/local/portkit/service/ServerService.java#L27) checks the Compose labels, project name, known service, container ID and loopback binding. It also recognizes older PortKit projects created with Compose input from standard input. This is why an unrelated Docker container may be visible in Docker Desktop and absent from PortKit.

A container's **state** tells you whether its process is running. Its **health** tells you whether the service inside is ready. A newly started database can be running while its health check is still waiting. The desktop client button depends on both.

### Follow container logs

Click **Logs** on a server row. PortKit requests the last 500 lines of standard output and standard error from that container. For a running server, it then follows new output. Stopped containers show their recent history. Use **Reconnect** or **Refresh** after restarting a server.

Search text and choose **Errors** or **Warnings** to narrow the view. These filters use keywords, so some messages may be misclassified. Scroll up to read earlier entries, or use **Pause** to freeze the display. **Resume** and **Jump to latest** return to the newest output. The viewer keeps the latest 2,000 lines in memory and shortens lines longer than 16,384 characters. **Download** saves the matching lines with UTC timestamps. Logs can contain passwords or other private data. Review them before sharing.

[LogController](PortKitMonitor/src/main/java/local/portkit/rest/LogController.java) streams newline-delimited JSON through the local monitor API. [ContainerLogService](PortKitMonitor/src/main/java/local/portkit/service/ContainerLogService.java) checks the full container ID against the current PortKit inventory. [DockerLogs](PortKitMonitor/src/main/java/local/portkit/integration/DockerLogs.java) runs Docker's log reader until the container stops or the browser disconnects. [useLogs](PortKitMonitor/ui/src/hooks/useLogs.js) buffers incoming lines for [LogsDialog](PortKitMonitor/ui/src/dialogs/LogsDialog.jsx). Closing the dialog ends the request and leaves the server running.

### What does the auto-stop timer measure?

Choose 30 minutes, 1 hour, 4 hours or 8 hours per server. [ServerService.check](PortKitMonitor/src/main/java/local/portkit/service/ServerService.java#L97) reads network counters and TCP connection tables inside the Linux container. It uses the service's internal port, such as 5432, to look for connected clients.

![IdleTimer.java tests active connections and changes in the network counters.](docs/code/09-idle.png)

In [IdleTimer.sample](PortKitMonitor/src/main/java/local/portkit/service/IdleTimer.java#L10), line 16 checks for an established connection. Lines 17–18 also reset the clock for changed receive counters, a container restart, clock reversal or a sampling gap longer than 90 seconds. A failed check resets tracking. At expiry the monitor checks once more before calling Docker stop.

This is an estimate of network activity. A connection pool can keep an idle database running. A long internal job without a connection may appear idle. Use auto-stop only when that trade-off makes sense. PortKit remembers the chosen duration in `portkit-autostop.json`. The countdown itself lives in memory and starts again when the monitor restarts.

## 8. What survives each action

| Action | Container | Database volume | Project manifest |
| --- | --- | --- | --- |
| Close the browser | Unchanged, monitoring continues | Kept | Kept |
| Exit Monitor or update | Unchanged, auto-stop countdowns start again | Kept | Kept |
| Stop | Kept in stopped state | Kept | Kept |
| Restart | Same container, restarted in place | Kept | Kept |
| Take a snapshot | Stopped while copying, then started | Kept, plus a separate copy | Kept |
| Restore or reset | Stopped, then started | Contents replaced after you type the port | Kept |
| Drop and keep data | Removed | Kept | Kept |
| Drop and delete data | Removed after validation | PortKit attempts permanent removal of the verified volume | Kept |
| CLI down | Project containers removed | Named volumes kept | Kept |

**Restart** is available for running servers. Confirm the server and port before restarting. Connected clients disconnect, and the dashboard shows startup health while the service becomes ready. Auto-stop stays enabled if you selected it, with a fresh interval once the server is healthy.

**Start** can resume a stopped container. After a drop, the container no longer exists. Recreate it with the same project directory and service to reuse its retained named volume. In particular, creating a new dashboard project on another port gives it a different directory. Keep a separate backup of any important data.

![The drop method verifies the intended volume before touching the container and only removes data when requested.](docs/code/10-drop.png)

The [React confirmation dialog](PortKitMonitor/ui/src/dialogs/DropDialog.jsx) and the [CLI prompt](PortKit/src/PortKit.java#L47) both end at [ServerService.drop](PortKitMonitor/src/main/java/local/portkit/service/ServerService.java#L172). The backend refreshes the target by ID and checks the expected port. Permanent deletion additionally requires typing that port. [verifiedVolume](PortKitMonitor/src/main/java/local/portkit/service/ServerService.java#L154) checks the container mount and Compose labels before removing anything. Container and volume deletion are separate Docker operations. If the second fails, the container may already be gone.

### Where do the files live?

| Item | Location |
| --- | --- |
| Installed monitor data on Windows | `%LOCALAPPDATA%\PortKit\Data` |
| Installed monitor data on macOS | `~/Library/Application Support/PortKit/Data` |
| Installed monitor data on Linux | `~/.local/share/PortKit/Data` |
| Dashboard project descriptions | `projects/<service>-<port>/portkit.json` under the monitor's working directory |
| CLI project descriptions and saved kits | The chosen CLI project directory |
| PostgreSQL rows and other persistent service data | Named volumes managed by Docker |
| Monitor startup errors | `monitor.log` for background launches or the terminal for a foreground session |

## 9. Updates, rollback and uninstall

A full installer contains the monitor JAR with its React bundle, the CLI JAR, launchers and a Java runtime for a specific OS and CPU. A feature release contains the two application JARs plus signed metadata. The same update can be used on all supported platforms. Runtime or bootstrap changes need a new installer.

Start with [UpdateDialog.jsx](PortKitMonitor/ui/src/dialogs/UpdateDialog.jsx). **Check for updates** asks the monitor to scan the local or shared update folder. **Update from file** posts the selected bytes to `/api/updates/upload`. The browser sends the file to the monitor on the same computer. The preview and installation are separate requests.

![UpdateService uses a public key to verify the signature before parsing the package metadata.](docs/code/11-update.png)

[UpdateService.verify](PortKitMonitor/src/main/java/local/portkit/service/UpdateService.java#L78) limits the file to 64 MiB, checks the signature against the bundled public key, validates the package format and rejects versions that are not newer. The current source keeps a single uploaded preview in memory for up to 15 minutes. A new upload replaces the previous preview.

When you confirm, [UpdateController.apply](PortKitMonitor/src/main/java/local/portkit/rest/UpdateController.java#L35) receives the fingerprint of the reviewed release. [stage](PortKitMonitor/src/main/java/local/portkit/service/UpdateService.java#L112) checks the selection and writes the two JARs to a new directory. The installed launcher waits for the old monitor to exit, then tries the staged version.

![MonitorLauncher starts the trial, records it as current and attempts fallback on startup failure.](docs/code/12-rollback.png)

In [MonitorLauncher.activate](PortKitMonitor/src/main/java/local/portkit/launcher/MonitorLauncher.java#L92), line 101 starts the trial and checks that the expected version responds. Line 104 switches the `current` file in one filesystem operation. The CLI also reads this marker. If startup fails, line 108 attempts to restart the previous version. This fallback covers application startup. It does not restore database contents.

The [release script](installers/release.ps1) builds and tests the applications. [sign.mjs](installers/sign.mjs) signs the release. Keep the private key outside the repository and never share it with clients. See the [installer guide](installers/README.md) for the complete release command and signing setup.

**Uninstall** starts a dedicated [prompt](PortKitMonitor/src/main/java/local/portkit/launcher/UninstallLauncher.java). Keep is the default. If deletion is selected, [UninstallService](PortKitMonitor/src/main/java/local/portkit/service/UninstallService.java) builds a list of verified local servers and volumes across projects, asks for exact confirmation through the launcher and checks the list again. Shared or changed volumes stop the operation. Older detached volumes without reliable ownership information are left alone.

## 10. Make and test your first change

A small way to learn the project is to change the explanation below the server list. Search [App.jsx](PortKitMonitor/ui/src/App.jsx) for **Auto-stop waits**. Edit only the sentence, then rebuild the UI. You do not need to change a Java controller to edit that text.

Run the following from the workspace root in PowerShell with JDK 21, Maven, Node.js and npm available. Stop a monitor using the same JAR before replacing it. Run the backend from the PortKitMonitor directory so its relative project paths stay consistent.

```powershell
npm.cmd --prefix PortKitMonitor/ui ci
npm.cmd --prefix PortKitMonitor/ui test
npm.cmd --prefix PortKitMonitor/ui run build
.\PortKit\build.ps1
Set-Location PortKitMonitor
mvn.cmd package
java -jar target/monitor-1.0.jar
```

Open [the dashboard](http://127.0.0.1:4781/) and check the sentence. In a second PowerShell window from the workspace root, run `.\PortKit\test.ps1` to exercise CLI confirmation and export behavior. Stop the foreground monitor with Ctrl+C. The installed copy uses its own files, so rebuilding the source JAR will not change the installed app.

### Where would you change a feature?

| Goal | Start here | How to check it |
| --- | --- | --- |
| Change what a row displays | [ServerRow.jsx](PortKitMonitor/ui/src/components/ServerRow.jsx) and [ServerList.jsx](PortKitMonitor/ui/src/components/ServerList.jsx) | Compare a stopped and a running row. |
| Change the connection text | [Templates.java](PortKitMonitor/src/main/java/local/portkit/service/Templates.java) and [template files](PortKitMonitor/src/main/resources/templates) | Preview properties and YAML for the same port. Check [ProjectServiceTest](PortKitMonitor/src/test/java/local/portkit/service/ProjectServiceTest.java). |
| Add another service | [ServiceCatalog](PortKitMonitor/src/main/java/local/portkit/service/ServiceCatalog.java), Compose and framework templates | Check validation, health, host binding and volume names. For SQL, also review project rules, desktop clients and UI service filters. |
| Change auto-stop behavior | [IdleTimer](PortKitMonitor/src/main/java/local/portkit/service/IdleTimer.java) and [ServerService](PortKitMonitor/src/main/java/local/portkit/service/ServerService.java) | Check [ServerServiceTest](PortKitMonitor/src/test/java/local/portkit/service/ServerServiceTest.java). |
| Change an HTTP contract | [REST controllers](PortKitMonitor/src/main/java/local/portkit/rest), [React API](PortKitMonitor/ui/src/api/monitor.js) and [CLI](PortKit/src/PortKit.java) | Run [controller tests](PortKitMonitor/src/test/java/local/portkit/rest/ControllerTest.java) and [UI tests](PortKitMonitor/ui/test/monitor.test.js). |

### Debugging shortcuts

* **A preview works but Start fails.** Check the port, then Docker and Compose. Preview only renders templates. Start also needs a working Docker engine, image availability and passing health checks.
* **An API request gets 403.** Check [WebConfiguration](PortKitMonitor/src/main/java/local/portkit/config/WebConfiguration.java). It checks the exact loopback host. POST requests also need a matching Origin and the PortKit header. Use the dashboard at 127.0.0.1. These checks are intended for local use.
* **A database looks empty after moving a project.** Compare the old and new project paths and Docker volume names before deleting anything.
* **Your change does not appear.** Verify which monitor owns port 4781. Rebuild React before packaging Spring Boot. The launcher can reuse an older running monitor.
* **An uploaded release is rejected.** Check the current version, publisher signature, file size and whether the preview has expired. Select the file again before installing.

For command references, see the [CLI README](PortKit/README.md), [monitor README](PortKitMonitor/README.md) and [installer README](installers/README.md). To regenerate the illustrated edition after editing this guide, run `.\docs\build-guide.ps1` in PowerShell 7 on Windows. Review the line ranges in that script whenever the source changes.

## License

PortKit is licensed under the [Apache License 2.0](LICENSE). Docker images that PortKit downloads have their own licenses.
