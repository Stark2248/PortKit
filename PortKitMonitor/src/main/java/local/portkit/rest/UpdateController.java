package local.portkit.rest;

import local.portkit.launcher.MonitorLauncher;
import local.portkit.service.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Map;

@RestController
@RequestMapping("/api/updates")
class UpdateController {
    private final UpdateService updates;
    private final MonitorService monitor;

    UpdateController(UpdateService updates, MonitorService monitor) {
        this.updates=updates;
        this.monitor=monitor;
    }

    @GetMapping("/version")
    String version() { return MonitorLauncher.version(); }

    @GetMapping
    UpdateService.Check check() throws IOException, GeneralSecurityException {
        return updates.check();
    }

    @PostMapping(value="/upload", consumes="application/octet-stream")
    UpdateService.Check upload(jakarta.servlet.http.HttpServletRequest request) throws IOException, GeneralSecurityException {
        return updates.upload(request.getInputStream());
    }

    record Apply(String fingerprint, boolean confirmed, boolean fromUpload) {}
    @PostMapping("/apply")
    ResponseEntity<?> apply(@RequestBody Apply request) throws IOException, GeneralSecurityException {
        if (!request.confirmed() || request.fingerprint()==null)
            throw new IllegalStateException("Confirm the selected release.");
        if (!monitor.beginShutdown()) throw new IllegalStateException("Monitor is restarting.");
        try {
            MonitorLauncher.schedule(updates.stage(request.fingerprint(),request.fromUpload()));
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            monitor.cancelShutdown();
            throw e;
        }
        monitor.closeAsync();
        return ResponseEntity.accepted().body(Map.of("restarting",true));
    }

    @ExceptionHandler({IOException.class, GeneralSecurityException.class, IllegalStateException.class})
    ResponseEntity<?> error(Exception e) {
        String message=e instanceof IllegalStateException ? e.getMessage() :
            e instanceof GeneralSecurityException ? "Signature verification failed. Get a fresh release from the publisher." :
            "Could not read or stage the update. Check the release file and folder permissions.";
        return ResponseEntity.status(409).body(Map.of("error",message));
    }
}
