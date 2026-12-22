package local.portkit.rest;

import local.portkit.service.KafkaUiService;
import java.util.Map;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/servers/{id}/kafka-ui")
class KafkaUiController {
    private final KafkaUiService service;
    KafkaUiController(KafkaUiService service) { this.service=service; }

    @GetMapping
    KafkaUiService.Status status(@PathVariable String id) { return service.status(id); }

    @PostMapping("/start")
    KafkaUiService.Status start(@PathVariable String id) { return service.start(id); }

    @PostMapping("/stop")
    KafkaUiService.Status stop(@PathVariable String id) { return service.stop(id); }

    @ExceptionHandler({IllegalArgumentException.class,IllegalStateException.class})
    ResponseEntity<?> error(RuntimeException ex) {
        return ResponseEntity.status(ex instanceof IllegalArgumentException ? 400 : 409)
            .body(Map.of("error",ex.getMessage()));
    }
}
