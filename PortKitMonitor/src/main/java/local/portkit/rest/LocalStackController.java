package local.portkit.rest;

import local.portkit.service.LocalStackService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/servers")
class LocalStackController {
    private final LocalStackService service;
    LocalStackController(LocalStackService service) { this.service=service; }

    @PostMapping("/{id}/localstack/resources")
    Map<String,List<String>> resources(@PathVariable String id) { return service.resources(id); }

    @ExceptionHandler({IllegalArgumentException.class,IllegalStateException.class})
    ResponseEntity<?> error(RuntimeException e) {
        return ResponseEntity.status(e instanceof IllegalArgumentException?400:409).body(Map.of("error",e.getMessage()));
    }
}
