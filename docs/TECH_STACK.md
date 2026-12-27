# PortKit Tech Stack

Verified against repository build and CI configuration (`PortKitMonitor/pom.xml`, `PortKitMonitor/ui/package.json`, `.github/workflows/ci.yml`, `PortKitMonitor/src/main/resources/application.properties`).

## Core Runtimes & Frameworks

| Component | Technology | Version | Source |
| --- | --- | --- | --- |
| Language (CLI & Monitor) | Java (Eclipse Temurin in CI) | `21` | `PortKitMonitor/pom.xml`, `ci.yml` |
| Backend framework | Spring Boot (`spring-boot-starter-parent`) | `3.5.16` | `PortKitMonitor/pom.xml` |
| Web stack | `spring-boot-starter-web` (embedded Tomcat, Jackson) | Managed by Boot `3.5.16` | `PortKitMonitor/pom.xml` |
| Backend testing | `spring-boot-starter-test` (JUnit 5) | Managed by Boot `3.5.16` | `PortKitMonitor/pom.xml` |
| Monitor JAR artifact | `local.portkit:monitor` (`monitor-1.0.jar`) | `1.0` (Maven version) | `PortKitMonitor/pom.xml` |
| Frontend library | React / React DOM | `18.2.0` | `PortKitMonitor/ui/package.json` |
| Frontend bundler | esbuild | `0.25.12` | `PortKitMonitor/ui/package.json` |
| UI test runner | Node.js built-in test runner (`node --test`) | Node `22` in CI | `package.json`, `ci.yml` |
| CLI | Standalone Java 21 (`PortKit/src/PortKit.java`) | Bundled with releases | `PortKit/` |

## Build & Tooling

| Tool | Purpose | Notes |
| --- | --- | --- |
| Maven (`mvn` / `mvn.cmd`) | Backend build, tests, and JAR packaging | `-f PortKitMonitor/pom.xml` |
| npm (`npm` / `npm.cmd`) | UI install, test, and esbuild bundling | Outputs `PortKitMonitor/src/main/resources/static/app.js` |
| PowerShell 7 (`pwsh`) | Preferred build/test/release scripting on Windows & CI | `PortKit/build.ps1` also supports Windows PowerShell 5.1 |
| Shell (`sh` / `bash`) | macOS/Linux CLI build and live database tests | `PortKit/build.sh`, `PortKit/test-live.sh` |
| Docker Engine + CLI | Container & volume lifecycle | Linux containers required |
| Docker Compose v2 | Declarative container orchestration via stdin JSON | `docker compose version` |
| GitHub Actions | PR and manual dispatch CI | `ubuntu-latest`, `macos-latest`, `windows-latest` |

## Runtime Defaults

From `PortKitMonitor/src/main/resources/application.properties`:

- `server.address=127.0.0.1`
- `server.port=4781` (development UI-only runs can override with `--server.port=14781`; CLI expects `4781`)
- `spring.jackson.deserialization.accept-float-as-int=false`
- `server.error.include-message=never`

## Supported Operating Systems

- Windows, macOS and glibc Linux each have x64 and aarch64 installer targets with a bundled Java 21 runtime. See [runtime pins](../installers/runtimes.json).
- Service container architecture support varies by upstream image (e.g., SQL Server requires Linux x86-64).

## Distribution & Update Format

- **Base installer**: OS-specific installer package bundling Java runtime, launcher, shortcuts, and compiled UI.
- **Incremental updates**: One signed `.portkit` archive (max 64 MiB) for all platforms, verified against the embedded public key (private signing key stays outside the repository at `$HOME/.portkit-signing/release.pem`).
- **Update folder override**: `PORTKIT_UPDATE_DIR` environment variable.
