# PortKit

With the monitor and Docker running, use `portkit search postgres --official` or `portkit search grafana/grafana` from any directory. The command lists Docker Hub repositories, stars, links and matching PortKit templates. Omit tags when searching. No images are pulled and no project files are created.

New to the code? Follow a CLI command from the terminal to Spring Boot in the [illustrated PortKit code tour](../README.md).

The [offline installers](../installers/README.md) include the CLI, monitor, dashboard and a private Java runtime. The instructions below cover unbundled builds.

The Java 21 CLI calls the same Spring Boot backend as the React dashboard. Start PortKit Monitor first, even for kit previews. A local Docker engine running Linux containers with Compose v2 is required for Docker commands. No Node.js runtime is required.

On macOS and Linux, start the packaged monitor from PortKitMonitor with `sh start-monitor.sh`. From PortKit run `sh portkit --help` or `./portkit --help`. If necessary, run `chmod +x portkit` first. Substitute `./portkit` for the Windows launcher in the examples. To build from source, run `sh build.sh` with JDK 21. The wrapper preserves your project directory.

From PortKitMonitor, run the backend in a separate terminal if it is not already running.

```powershell
java -jar target/monitor-1.0.jar
```

From PortKit, run `.\build.ps1` with JDK 21 to rebuild the CLI. The Windows launcher uses `build/portkit.jar`. You can also run `java -jar build/portkit.jar --help`. Project and kit files are read or written by the client. The backend at http://127.0.0.1:4781 validates services, generates kits and operates Docker.

From the PortKit folder, try the PostgreSQL demo using the pgvector image.

```powershell
.\portkit.cmd up --project demo
.\portkit.cmd status --project demo
.\portkit.cmd stop pgvector --project demo
.\portkit.cmd start pgvector --project demo
.\portkit.cmd down --project demo
```

## Add services to your project

Replace the path with your existing project folder.

```powershell
.\portkit.cmd up postgres:5433 kafka redis --project "C:\work\my-app"
```

PortKit keeps the requested PostgreSQL port. For Kafka and Redis, it tries their default ports first and checks higher ports until it finds a free one. It saves the chosen ports in the new project's `portkit.json`, for example `["postgres:5433","kafka:9092","redis:6379"]`. Subsequent runs reuse the saved ports. Edit the file to change the list or ports. Without `--project`, PortKit uses the current directory.

```powershell
.\portkit.cmd up --project "C:\work\my-app"
```

The first run needs access to Docker Hub for any missing images. After health checks pass, copy the printed connection settings into your host application's environment. PortKit leaves existing .env files untouched.

| Name | Default host port | Setting |
| --- | --- | --- |
| postgres | 5432 | DATABASE_URL |
| pgvector | 5432 | DATABASE_URL |
| oracle | 1521 | ORACLE_DSN, JDBC_DATABASE_URL |
| kafka | 9092 | KAFKA_BOOTSTRAP_SERVERS |
| redis | 6379 | REDIS_URL |
| mongodb | 27017 | MONGODB_URI |
| mysql | 3306 | MYSQL_HOST, MYSQL_PORT |
| rabbitmq | 5672 | RABBITMQ_URL |
| elasticsearch | 9200 | ELASTICSEARCH_URL |
| minio | 9000 | MINIO_ENDPOINT |
| keycloak | 8080 | KEYCLOAK_URL |
| mailpit | 1025 | SMTP_HOST, SMTP_PORT |
| localstack | 4566 | AWS_ENDPOINT_URL |
| sqlserver | 1433 | MSSQL_HOST, MSSQL_PORT |
| prometheus | 9090 | PROMETHEUS_URL |
| grafana | 3000 | GRAFANA_URL |

For example, run `portkit up mongodb rabbitmq mailpit` in a new project folder. Open **Connect** in the monitor for each [management console](../README.md#additional-services). For SQL Server Developer, review Microsoft's license and use `portkit up sqlserver --accept-sqlserver-eula` only if you agree. Repeat the flag on each SQL Server `up`. PortKit does not store acceptance in the manifest.

Add a version with `postgres@17`, `mysql@8.0` or `mongodb@7.0`. Use a new project folder to change versions, because each version keeps separate data.

Choose one primary SQL database per project. The pgvector image includes the extension files. Enable the extension in your database with `CREATE EXTENSION IF NOT EXISTS vector;` if needed.

For Oracle Database Free, use a separate existing project folder with `.\portkit.cmd up oracle:1521 --project "C:\work\oracle-app"`. Retrieve the connection details with `.\portkit.cmd kit oracle --project "C:\work\oracle-app"`. Use service name FREEPDB1 and application user PORTKIT. The application password is a fixed local development default. Keep Docker logs private because the Oracle image can print its generated administrative password at startup.

### Custom images

Describe a Docker Hub image in a JSON file and give it a host port. PortKit saves the description in `portkit.json`, so later runs only need `portkit up`.

```json
{"repository":"nginx","tag":"alpine","containerPort":80,"environment":{"REGION":"eu"},"volumeName":"files","volumePath":"/data"}
```

```powershell
.\portkit.cmd up postgres custom:8080 --custom nginx.json --project example
```

The file may contain passwords. PortKit writes them to `portkit.json` too, so keep both out of version control.

## Run your application

```powershell
.\portkit.cmd run -- npm start
.\portkit.cmd run postgres redis -- mvn spring-boot:run
```

`run` starts the project's services, waits until they are ready and starts your command with the connection settings as environment variables. No `.env` file is needed. PortKit's values replace variables with the same name. The command runs in the current directory, and PortKit returns its exit code. The services keep running afterwards. Name services only the first time, in a folder without `portkit.json`.

## Connection kits

After startup, use these commands to see the settings again or save a dotenv file in the target project.

```powershell
.\portkit.cmd kit --project example
.\portkit.cmd kit postgres --project example
.\portkit.cmd kit --save --project example
```

The kit reads portkit.json even when Docker is stopped. Run up after editing ports to apply them. PostgreSQL includes a connection URI, a JDBC URL and separate PGHOST, PGPORT, PGDATABASE, PGUSER and PGPASSWORD values. For Java, pass PGUSER and PGPASSWORD alongside the JDBC URL. Redis includes its URL, host, port and database index. Kafka includes its bootstrap address and security protocol.

Load .env.portkit explicitly in your app or copy the relevant settings. Keep this plaintext file out of version control. Add .env.portkit to your own project's .gitignore. Saving never overwrites an existing file. Move the old export before regenerating it.

## Framework setup

Run these from PortKit and replace example with your app directory. Add `--save` to create the indicated file there. Without it the command prints a preview. Include a service name after `kit` to limit the output.

```powershell
.\portkit.cmd kit --framework spring-boot --project example
.\portkit.cmd kit --framework spring-boot-yml --project example
.\portkit.cmd kit postgres --framework django --project example
.\portkit.cmd kit --framework express --project example
.\portkit.cmd kit --framework dotnet --project example
```

| Target | Generated file | How to use it |
| --- | --- | --- |
| Spring Boot YAML | application-portkit.yml | Use this or the properties file and activate the portkit profile. Multi-service projects use one spring section. |
| Spring Boot 3.x | application-portkit.properties | Add missing Maven dependencies from the comments to pom.xml. Launch from the project root with the application argument `--spring.profiles.active=portkit`. |
| Django 5.x | portkit_settings.py | Run the pip command in the comments. Merge the settings into your local settings module, preserving any additional database or cache aliases. Kafka clients use the custom KAFKA_CONFIG dictionary. |
| SQLAlchemy | portkit_config.py | Import the URLs in your application. Install the drivers named in the comments. |
| Prisma | .env.portkit | Load it before Prisma starts. The name matches the environment kit, so a project can hold only one of them. |
| Go | portkit.go | Copy it into your package. The comments name the driver modules. |
| .NET | appsettings.PortKit.json | Add it with `AddJsonFile`. It contains connection strings and settings. |
| Express / Node.js | portkit-clients.mjs | Run the npm command in the comments. Import the module from your server using the appropriate relative path. Available exports depend on the selected services and can include pool, redis and kafka. |

These files are for apps running on the host. They contain local credentials. Add generated filenames to your project's .gitignore. PortKit neither installs app packages nor edits your existing source files.

## Check, script and copy

```powershell
.\portkit.cmd doctor
.\portkit.cmd list --json
.\portkit.cmd status --json --project demo
.\portkit.cmd logs postgres -f --project demo
.\portkit.cmd export --save --project demo
```

`doctor` checks Docker, Compose, Linux containers, the monitor and its port, versions and disk space. It exits with code 1 if a check fails. `export` writes `compose.portkit.yml` with public images only, for a teammate or a CI job without PortKit. Its data starts empty.

An installed `portkit` starts the monitor when it is not running. A copy built from source does not.

## Snapshots and seed files

```powershell
.\portkit.cmd seed postgres schema.sql --project demo
.\portkit.cmd snapshot postgres before-migration --project demo
.\portkit.cmd snapshots postgres --project demo
.\portkit.cmd restore postgres before-migration --project demo
.\portkit.cmd reset postgres --project demo
```

`restore` and `reset` replace the current data. Type the displayed port to confirm. Any other answer cancels. PortKit first saves the current data as an automatic snapshot and keeps the last three per server. Add `--no-snapshot` to skip that when disk space is short. The old data is then gone.

### Move data to another computer

```powershell
.\portkit.cmd export-data postgres shop.portkit.tar.gz --project demo
.\portkit.cmd import-data postgres shop.portkit.tar.gz --project demo
```

`export-data` stops the server while it copies and never overwrites a file. Without a file name it creates one in the current directory. `import-data` needs a server of the same service and version, asks for the port and first makes an automatic snapshot. The file is not encrypted and holds everything in the database. PostgreSQL, Oracle and SQL Server files only work on the same processor type. `portkit export` is different: it writes a Compose file without data.

## Manage services

To remove one server, use its service name from portkit.json and select the project folder.

```powershell
.\portkit.cmd drop pgvector --project demo
```

Check the displayed project, service, live port and state. Press Enter at the data prompt to keep the Docker volume. To delete it permanently, answer yes and type the displayed port. The final prompt requires an explicit y or yes for either choice. Press Enter there to cancel. A wrong port or missing response also cancels.

Drop disconnects clients and removes only that container. It leaves portkit.json unchanged. A future up recreates the service and can reuse its retained data. Remove its entry from a multi-service manifest if you want it to stay removed.

Use the same project folder for each command. Use `config` to preview Compose settings, `status` to inspect containers and `logs` for recent output. If a port is busy, edit the number in portkit.json and run `up` again. A failed startup can leave some containers running.

`down` removes the project's containers and network while keeping named data volumes. Running `up` also removes containers for services deleted from the list. The absolute project path identifies the stack, so moving a folder changes which volumes it uses. Stop the original stack before moving it.

For trusted local development only. Host ports bind to 127.0.0.1. PostgreSQL uses the database and user app with password localdev. Redis and single-node Kafka use no authentication. Other local processes can access these services.

On Linux with Docker, `PortKit/test-live.sh postgres@17` checks seeding, snapshots, restore, reset and `run` against a real database. Run `.\test.ps1` with the backend running for CLI export tests. Run `mvn.cmd test` in PortKitMonitor for shared configuration and lifecycle tests.
