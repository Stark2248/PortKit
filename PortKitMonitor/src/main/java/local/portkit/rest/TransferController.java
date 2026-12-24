package local.portkit.rest;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.*;
import local.portkit.service.TransferService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.util.Map;

@RestController
@RequestMapping("/api")
class TransferController {
    private final TransferService transfers;

    TransferController(TransferService transfers) { this.transfers=transfers; }

    @PostMapping("/servers/{id}/export")
    TransferService.Export export(@PathVariable String id) throws IOException { return transfers.export(id); }

    // The random token stands in for the X-PortKit header, which a browser download cannot send.
    @GetMapping("/exports/{token}")
    void download(@PathVariable String token,HttpServletResponse response) throws IOException {
        var file=transfers.find(token);
        response.setContentType("application/gzip");
        response.setContentLengthLong(file.size());
        response.setHeader("Content-Disposition","attachment; filename=\""+file.file()+"\"");
        transfers.send(token,response.getOutputStream());
    }

    @PostMapping(value="/servers/{id}/import",consumes="application/octet-stream")
    JsonNode load(@PathVariable String id,@RequestParam boolean confirmed,@RequestParam String typedPort,
                  @RequestParam(defaultValue="true") boolean keepCurrent,HttpServletRequest request) throws IOException {
        if(!confirmed) throw new IllegalArgumentException("Confirm the import before replacing data.");
        return transfers.load(id,request.getInputStream(),typedPort,keepCurrent);
    }

    @ExceptionHandler({IllegalArgumentException.class,IllegalStateException.class})
    ResponseEntity<?> error(RuntimeException ex) {
        return ResponseEntity.status(ex instanceof IllegalArgumentException?400:409).body(Map.of("error",ex.getMessage()));
    }

    @ExceptionHandler(IOException.class)
    ResponseEntity<?> transfer(HttpServletResponse response) {
        // A broken download already sent its headers.
        return response.isCommitted()?null:ResponseEntity.status(409)
            .body(Map.of("error","The data file could not be transferred. Check the free disk space on this computer."));
    }
}
