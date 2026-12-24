package local.portkit.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import local.portkit.service.ContainerLogService;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping("/api/servers")
class LogController {
    private final ContainerLogService logs;
    private final ObjectMapper json;

    LogController(ContainerLogService logs,ObjectMapper json) {
        this.logs=logs;
        this.json=json;
    }

    // The CLI reads lines, not JSON. An empty batch becomes a NUL byte so a closed terminal is noticed.
    @PostMapping(value="/{id}/logs/text")
    void text(@PathVariable String id,@RequestParam(defaultValue="false") boolean follow,HttpServletResponse response) throws IOException {
        response.setContentType("text/plain");
        response.setCharacterEncoding("UTF-8");
        var output=response.getOutputStream();
        try {
            logs.stream(id,follow,batch->{
                if(batch.lines().isEmpty()) output.write(0);
                for(String line:batch.lines()) output.write((line+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
                output.flush();
            });
        } catch(IllegalArgumentException|IllegalStateException e) {
            if(!response.isCommitted()) response.setStatus(e instanceof IllegalArgumentException?400:409);
            output.write(e.getMessage().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            output.flush();
        } catch(IOException disconnected) { /* The CLI stopped. DockerLogs has already stopped the follower. */ }
    }

    // POST uses PortKit's existing origin and monitor-header checks for sensitive output.
    @PostMapping("/{id}/logs")
    void stream(@PathVariable String id,HttpServletResponse response) throws IOException {
        response.setContentType("application/x-ndjson");
        response.setCharacterEncoding("UTF-8");
        var output=response.getOutputStream();
        ContainerLogService.Sink send=batch->{
            output.write(json.writeValueAsBytes(batch));
            output.write('\n');
            output.flush();
        };
        try {
            logs.stream(id,send);
        } catch(IllegalArgumentException|IllegalStateException e) {
            if(!response.isCommitted()) response.setStatus(e instanceof IllegalArgumentException?400:409);
            output.write(json.writeValueAsBytes(Map.of("error",e.getMessage())));
            output.write('\n');
            output.flush();
        } catch(IOException disconnected) {
            // The browser closed the dialog. DockerLogs has already stopped the follower.
        }
    }
}
