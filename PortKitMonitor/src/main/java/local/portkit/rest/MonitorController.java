package local.portkit.rest;

import local.portkit.service.MonitorService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/monitor")
class MonitorController {
    private final MonitorService monitor;
    MonitorController(MonitorService monitor) { this.monitor=monitor; }

    @GetMapping("/status")
    String status() { return monitor.status(); }

    record Exit(boolean confirmed) {}
    @PostMapping("/exit")
    void exit(@RequestBody Exit request,HttpServletResponse response) throws IOException {
        if(!request.confirmed()) { response.sendError(400); return; }
        if(!monitor.beginShutdown()) { response.sendError(409); return; }
        try {
            response.setStatus(202);
            response.setContentType("application/json");
            response.getWriter().write("{\"stopping\":true}");
            response.flushBuffer();
        } finally {
            // Closing on the request thread would block graceful HTTP shutdown.
            monitor.closeAsync();
        }
    }
}
