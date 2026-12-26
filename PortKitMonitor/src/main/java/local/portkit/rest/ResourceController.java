package local.portkit.rest;

import local.portkit.service.*;
import java.util.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/resources")
class ResourceController {
    private final ResourceMonitor monitor;
    ResourceController(ResourceMonitor monitor) { this.monitor=monitor; }

    @GetMapping
    ResourceMonitor.Overview overview() { return monitor.overview(); }

    @GetMapping("/{id}/history")
    List<ResourceMonitor.Point> history(@PathVariable String id,@RequestParam int minutes) {
        return monitor.history(id,minutes);
    }

    @GetMapping("/{id}/usage")
    ServiceUsage usage(@PathVariable String id,@RequestParam int minutes) {
        return monitor.usage(id,minutes);
    }

    @PostMapping("/{id}/alerts")
    ResourceMonitor.Overview configure(@PathVariable String id,@RequestBody ResourceAlerts.Settings config) {
        return monitor.configure(id,config);
    }

    @ExceptionHandler({IllegalArgumentException.class,IllegalStateException.class})
    ResponseEntity<?> error(RuntimeException e) {
        return ResponseEntity.status(e instanceof IllegalArgumentException?400:409).body(Map.of("error",e.getMessage()));
    }
}
