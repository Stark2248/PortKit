package local.portkit.rest;

import com.fasterxml.jackson.databind.JsonNode;
import local.portkit.service.ProvisioningService;
import local.portkit.service.WorkspaceService;
import local.portkit.service.ServerService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/workspaces")
class WorkspaceController {
    private final WorkspaceService workspaces;
    private final ProvisioningService provisioning;

    private final ServerService servers;

    WorkspaceController(WorkspaceService workspaces, ProvisioningService provisioning, ServerService servers) {
        this.servers = servers;
        this.workspaces = workspaces;
        this.provisioning = provisioning;
    }

    @GetMapping
    List<WorkspaceService.Workspace> list() {
        return workspaces.list();
    }

    @PostMapping
    WorkspaceService.Workspace create(@RequestBody WorkspaceService.WorkspaceRequest request) {
        return workspaces.create(request);
    }

    @PostMapping("/assign")
    List<WorkspaceService.Workspace> assign(@RequestBody AssignRequest request) {
        return workspaces.assign(request.serverId(), request.workspaceId(), request.remove());
    }

    @PostMapping("/{id}/lifecycle")
    WorkspaceService.ActionResult change(@PathVariable String id, @RequestBody ActionRequest request) {
        return workspaces.change(id, request.action(), request.serverIds(), servers);
    }

    @PostMapping("/{id}")
    WorkspaceService.Workspace update(@PathVariable String id, @RequestBody WorkspaceService.WorkspaceRequest request) {
        return workspaces.update(id, request);
    }

    @PostMapping("/{id}/delete")
    Map<String, Boolean> delete(@PathVariable String id) {
        workspaces.delete(id);
        return Map.of("deleted", true);
    }

    @PostMapping("/{id}/kit")
    JsonNode kit(@PathVariable String id, @RequestBody KitRequest request) {
        return workspaces.kit(id, request.framework(), provisioning);
    }

    record AssignRequest(String serverId, String workspaceId, boolean remove) {}
    record ActionRequest(String action, List<String> serverIds) {}
    record KitRequest(String framework) {}

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    ResponseEntity<?> error(RuntimeException ex) {
        return ResponseEntity.status(ex instanceof IllegalArgumentException ? 400 : 409)
            .body(Map.of("error", ex.getMessage()));
    }
}
