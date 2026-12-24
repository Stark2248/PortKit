# PortKit Coding Standards

Development rules and conventions for changes across the Spring Boot monitor, React dashboard, Java CLI, and build scripts. See [instruction.md](../instruction.md) for full runbooks.

## Layering & Ownership

- **Spring Boot services (`local.portkit.service`)**: Own shared validation, port allocation, provisioning, connection kit generation, and safety checks. Avoid duplicating business logic in controllers or the CLI.
- **REST controllers (`local.portkit.rest`)**: Keep controllers thin — parse inputs, enforce confirmation flags where required, delegate to services, and map exceptions cleanly to HTTP status codes (`400` invalid input, `409` conflict/state error, `502` upstream registry failure where applicable).
- **Models (`local.portkit.model`)**: Prefer immutable Java records for request and response contracts. Keep `accept-float-as-int=false` in mind for numeric JSON inputs.
- **Docker integration (`local.portkit.integration`)**:
  - Pass Docker CLI arguments as separate process arguments — never build shell command strings.
  - Generate Compose configurations using a JSON serializer — never hand-concatenate YAML/JSON with user input.
  - Keep raw Docker diagnostics and credentials out of user-facing errors and test logs.
- **CLI (`PortKit/src/PortKit.java`)**: Focus on argument parsing, interactive prompts, local `portkit.json` I/O, and formatted output. Reuse the monitor API for server operations.
- **React dashboard (`PortKitMonitor/ui/src/`)**:
  - HTTP calls go in `api/`.
  - Workflow state belongs in hooks or the owning component.
  - Reusable presentational UI goes in `components/`.
  - Modal flows go in `dialogs/`.
  - Edit `ui/src/` and rebuild with `npm run build`; do not hand-edit generated `static/app.js`.

## Security & Data Safety

- **Loopback only**: Never bind the monitor or published service ports to `0.0.0.0` or non-loopback interfaces.
- **Preserve request guards**: Do not weaken `Host`, `Origin`, `X-PortKit`, CSP, or `Cache-Control: no-store` checks in `WebConfiguration.java`.
- **Validate untrusted input server-side**: Validate image names, tags, ports, snapshot names, and archive paths on the backend (even if the UI also validates).
- **Guard destructive operations**:
  - Recheck container identity and port before destructive actions (drop, restore, reset, import, volume delete).
  - Require explicit confirmation flags (`confirmed: true`) and repeated port/name confirmation where already enforced.
  - Keep volume deletion separate from container drop.
- **Secrets & public repo hygiene**: Never commit private signing keys, credentials, machine-specific paths, local monitor state files, or generated connection kits. Respect `.gitignore`.

## Backward Compatibility

- Preserve existing `portkit.json` manifest schemas, service IDs, Docker labels, and volume names.
- Check how changes affect stopped servers, companion containers, and prior installations.
- Keep build outputs (`static/app.js`, JARs, caches, `dist/*.portkit`) distinct from source edits.

## Testing Expectations

- Add tests for both the success path and failure/validation cases.
- **Unit tests** must run without requiring a live Docker engine by default.
- **Live Docker tests** must be opt-in behind system properties (e.g., `-Dcustom.docker.test=true`) and must only touch disposable test-owned containers and volumes.
- **Windows compatibility**:
  - Keep `PortKit/build.ps1` compatible with both PowerShell 7 and Windows PowerShell 5.1 (avoid treating Java diagnostic stderr as a fatal error while keeping real compiler failures fatal).
  - Isolate tests that require elevated OS privileges (such as symlink creation in `ProjectFoldersTest.java`) so missing privileges skip only that test case.
- Verify Surefire reports before claiming all Maven tests executed.

## Documentation & Commits

- Update the relevant README and [context.md](../context.md) when user-visible behavior changes.
- Stage explicit paths on focused branches and inspect `git diff --cached` before committing.
- Keep unrelated pre-existing edits untouched.
