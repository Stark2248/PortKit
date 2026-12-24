package local.portkit.rest;

import local.portkit.service.ProvisioningService;
import local.portkit.service.SeedService;
import local.portkit.service.ServerService;
import local.portkit.service.SnapshotService;
import local.portkit.model.ServerRequest;
import local.portkit.model.DropRequest;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.UUID;
import local.portkit.integration.PullProgress;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class ServerController {
    private final ServerService servers;
    private final ProvisioningService provisioning;
    private final SnapshotService snapshots;
    private final SeedService seeds;

    ServerController(ServerService servers, ProvisioningService provisioning,
                     SnapshotService snapshots, SeedService seeds) {
        this.seeds = seeds;
        this.servers = servers;
        this.provisioning = provisioning;
        this.snapshots = snapshots;
    }

    @GetMapping("/catalog")
    Map<String,Object> catalog() {
        return provisioning.catalog();
    }

    @GetMapping("/servers")
    JsonNode list() {
        return servers.rows();
    }

    /** A plain table for the CLI, optionally limited to one project folder. */
    @GetMapping(value="/servers/text", produces="text/plain;charset=UTF-8")
    String table(@RequestParam(defaultValue="") String dir) {
        var text = new StringBuilder(String.format("%-14s %-6s %-11s %s", "SERVICE", "PORT", "STATUS", "PROJECT"));
        for (var row : servers.refresh()) {
            if (!dir.isEmpty() && !dir.equals(row.path("dir").asText())) continue;
            String state = row.path("state").asText(), health = row.path("health").asText();
            String version = row.path("version").asText();
            text.append(String.format("%n%-14s %-6s %-11s %s", row.path("service").asText() + (version.isEmpty() ? "" : "@" + version),
                row.path("port").asText(), state.equals("running") && !health.isEmpty() ? health : state, row.path("dir").asText()));
        }
        return text.toString();
    }

    @GetMapping("/servers/project")
    JsonNode project(@RequestParam String dir) {
        var rows = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.arrayNode();
        for (var row : servers.refresh()) if (dir.equals(row.path("dir").asText())) rows.add(row);
        return rows;
    }

    record ProjectKit(String dir, String framework) {}

    @PostMapping("/kit/project")
    JsonNode projectKit(@RequestBody ProjectKit request) {
        return provisioning.projectKit(request.dir(), request.framework());
    }

    @PostMapping("/refresh")
    JsonNode refresh() {
        return servers.refresh();
    }

    @PostMapping("/servers")
    JsonNode create(@RequestBody ServerRequest request,@RequestParam(required=false) UUID operation) {
        return operation==null ? provisioning.create(request) : provisioning.create(request,operation);
    }

    @GetMapping("/servers/progress")
    PullProgress progress(@RequestParam UUID operation) {
        return provisioning.progress(operation);
    }

    @PostMapping("/images/start")
    JsonNode custom(@RequestBody local.portkit.model.CustomImageRequest request,@RequestParam(required=false) UUID operation) {
        return provisioning.custom(request,operation);
    }

    @PostMapping("/kit")
    JsonNode kit(@RequestBody ServerRequest request) {
        return provisioning.kit(request);
    }

    @PostMapping("/servers/{id}/drop")
    JsonNode drop(@PathVariable String id, @RequestBody DropRequest request) {
        return servers.drop(id, request);
    }

    @PostMapping("/servers/{id}/{action}")
    JsonNode change(@PathVariable String id, @PathVariable String action) {
        return servers.action(id, action);
    }

    record AutoStopRequest(Integer minutes) {}

    @PostMapping("/servers/{id}/auto-stop")
    JsonNode autoStop(@PathVariable String id, @RequestBody AutoStopRequest request) {
        return servers.autoStop(id, request.minutes());
    }

    @GetMapping("/volumes")
    JsonNode volumes() {
        return snapshots.inventory();
    }

    record Snapshot(String name) {}

    @PostMapping("/servers/{id}/snapshots")
    JsonNode snapshot(@PathVariable String id, @RequestBody Snapshot request) {
        return snapshots.create(id, request.name());
    }

    @GetMapping(value="/servers/{id}/snapshots/text", produces="text/plain;charset=UTF-8")
    String snapshotNames(@PathVariable String id) {
        return snapshots.names(id);
    }

    // Both replace a server's current data, so both repeat its port like Drop does.
    // Without "keepCurrent" the current data is copied to an automatic snapshot first.
    record Replace(boolean confirmed, String snapshot, String typedPort, Boolean keepCurrent) {
        boolean keep() { return !Boolean.FALSE.equals(keepCurrent); }
    }

    @PostMapping("/servers/{id}/restore")
    JsonNode restore(@PathVariable String id, @RequestBody Replace request) {
        if (!request.confirmed()) throw new IllegalArgumentException("Confirm the restore before replacing data.");
        return snapshots.restore(id, request.snapshot(), request.typedPort(), request.keep());
    }

    @PostMapping("/servers/{id}/reset")
    JsonNode reset(@PathVariable String id, @RequestBody Replace request) {
        if (!request.confirmed()) throw new IllegalArgumentException("Confirm the reset before deleting data.");
        return snapshots.reset(id, request.typedPort(), request.keep());
    }

    @PostMapping(value="/servers/{id}/seed", consumes="application/octet-stream")
    Map<String,Boolean> seed(@PathVariable String id, jakarta.servlet.http.HttpServletRequest request) throws java.io.IOException {
        seeds.seed(id, request.getInputStream());
        return Map.of("seeded", true);
    }

    @PostMapping("/volumes/{name}/recreate")
    JsonNode recreate(@PathVariable String name) {
        return snapshots.recreate(name);
    }

    record Delete(boolean confirmed, String typedName) {}

    @PostMapping("/volumes/{name}/delete")
    JsonNode deleteVolume(@PathVariable String name, @RequestBody Delete request) {
        if (!request.confirmed()) throw new IllegalArgumentException("Confirm the deletion.");
        return snapshots.delete(name, request.typedName());
    }

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    ResponseEntity<?> error(RuntimeException ex) {
        return ResponseEntity.status(ex instanceof IllegalArgumentException ? 400 : 409)
            .body(Map.of("error", ex.getMessage()));
    }
}
