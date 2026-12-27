# PortKit roadmap and handoff

This checklist describes the workspace feature branch at `9fa02ad`. [PR #6](https://github.com/Stark2248/PortKit/pull/6) targets `feat/project-workspaces`. Check the current branch before assuming a feature is in main or in a signed release.

Read [developer instructions](instruction.md), [project context](context.md) and the [architecture](docs/ARCHITECTURE.md) before changing behavior. The [older improvements review](docs/IMPROVEMENTS.md) is historical.

## Resource management roadmap

| # | Feature | Effort | Status |
| --- | --- | --- | --- |
| 1 | Service usage statistics | - | Implemented on this branch with 7-day and 30-day history |
| 2 | Shared services | - | Implemented on this branch with workspace-aware start and stop |
| 3 | Intelligent idle shutdown | Medium | Planned enhancement to the existing idle timer |
| 4 | Memory-budget-based resource reclamation | Medium | Planned enhancement to the existing alerts |
| 5 | On-demand wake-up proxy | High | Planned |
| 6 | Predictive workspace pre-warming | High | Planned |

## What works now

- **Workspaces** support Blocks and List views, multi-select in Blocks, drag-to-link, membership checkboxes and combined connection kits. Removing one link preserves the others. Workspace choices survive Monitor restarts.
- **Shared services** run once. The last workspace to release a service through Stop all stops it. Group actions apply to visible members. Server-level controls and idle auto-stop can still affect every workspace.
- **Usage** measures observed container runtime, starts, CPU, memory and disk. It excludes Monitor downtime and cannot identify application requests. A recreated container gets a new ID and history.
- **Existing safeguards** include opt-in idle timers and a global memory alert. The current budget never stops a server automatically.

## Proposed acceptance checks

These are design starting points. Confirm the intended policy before implementing automatic actions.

### 3. Intelligent idle shutdown

- [ ] Keep automatic shutdown opt-in. Show the last observed activity and explain why a server is eligible or protected.
- [ ] Check live connections, traffic, shared workspace demand and in-progress data operations before stopping. Skip uncertain or stale readings.
- [ ] Test idle, busy and shared servers, Monitor restarts and clients with connection pools. Runtime alone cannot establish inactivity.

### 4. Memory-budget-based resource reclamation

- [ ] Keep alerts as the default. Offer a preview of eligible idle services and estimated memory savings before enabling automatic stops.
- [ ] Use sustained budget pressure, prioritize unused services, remeasure after each stop and prevent repeated stop/start cycles.
- [ ] Test missing metrics and the case where all candidates are protected. Never drop containers or delete data to recover memory.

### 5. On-demand wake-up proxy

- [ ] Prototype one TCP service with a stable loopback endpoint and separate backend port. Preserve direct connections for users who opt out.
- [ ] Coalesce simultaneous first connections into one startup. Bound waiting time, check readiness and explain failures.
- [ ] Test cold starts, port conflicts, Monitor restarts and client timeouts. Check advertised broker addresses separately before adding Kafka.

### 6. Predictive workspace pre-warming

- [ ] Decide which local events can indicate workspace demand. Current container samples cannot distinguish two workspaces using one broker.
- [ ] Offer an opt-in preview and cancellation. Respect memory headroom, manual stops and shared memberships.
- [ ] Compare startup latency and unused runtime with a baseline. Test sparse history and changing usage patterns.

## Verification and remaining work

- [x] UI tests and production build passed. The backend suite passed with opt-in and environment-dependent skips. See [validation notes](context.md#handoff-snapshot).
- [x] Live Kafka test verified message delivery after stopping one workspace and broker exit after stopping the second. [Repeat the test](PortKitMonitor/README.md#sharing-services-across-workspaces).
- [x] Workspace state, usage files and generated dashboard bundles are ignored by Git.
- [ ] Check drag and drop, duplicate links, Unassigned, keyboard focus, compact cards and multi-select on desktop and narrow screens.
- [ ] Add controller and browser interaction tests. Check partial failures and API status codes.
- [ ] Decide whether workspace links should follow a recreated service. They currently use the Docker container ID.
- [ ] Verify packaging and CI on the target commit before preparing a release.
