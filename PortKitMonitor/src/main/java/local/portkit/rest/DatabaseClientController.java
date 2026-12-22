package local.portkit.rest;

import local.portkit.service.DatabaseClientService;
import java.util.Map;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class DatabaseClientController {
    private final DatabaseClientService service;
    DatabaseClientController(DatabaseClientService service) { this.service=service; }

    @GetMapping("/clients")
    Map<String,String> clients(@RequestParam(defaultValue="postgres") String service) {
        return this.service.clients(service);
    }

    @PostMapping("/servers/{id}/pgadmin-profile")
    Map<String,Object> profile(@PathVariable String id) {
        return service.pgAdminProfile(id);
    }

    @PostMapping("/servers/{id}/open/{client}")
    Map<String,String> open(@PathVariable String id,@PathVariable String client) {
        return Map.of("message",service.open(id,client));
    }

    @ExceptionHandler({IllegalArgumentException.class,IllegalStateException.class})
    org.springframework.http.ResponseEntity<?> error(RuntimeException e) {
        return org.springframework.http.ResponseEntity.badRequest().body(Map.of("error",e.getMessage()));
    }
}
