package local.portkit.rest;

import local.portkit.service.ProvisioningService;
import local.portkit.service.ServerService;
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

    ServerController(ServerService servers, ProvisioningService provisioning) {
        this.servers = servers;
        this.provisioning = provisioning;
    }

    @GetMapping("/catalog")
    Map<String,Object> catalog() {
        return provisioning.catalog();
    }

    @GetMapping("/servers")
    JsonNode list() {
        return servers.rows();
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

    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    ResponseEntity<?> error(RuntimeException ex) {
        return ResponseEntity.status(ex instanceof IllegalArgumentException ? 400 : 409)
            .body(Map.of("error", ex.getMessage()));
    }
}
