package local.portkit.rest;

import local.portkit.service.ProjectService;
import java.io.IOException;
import org.springframework.http.*;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(value="/api/project",produces=MediaType.TEXT_PLAIN_VALUE)
class ProjectController {
    private final ProjectService projects;

    ProjectController(ProjectService projects) { this.projects=projects; }

    @PostMapping("/manifest")
    String manifest(@RequestParam MultiValueMap<String,String> params) {
        return projects.manifest(params.get("spec"),params.getFirst("manifest"),
            params.getFirst("custom"),params.getFirst("scrape"));
    }

    @PostMapping("/{action}")
    ResponseEntity<String> run(@PathVariable String action,@RequestParam String directory,
            @RequestParam String manifest,@RequestParam(defaultValue="env") String framework,
            @RequestParam(defaultValue="") String service,
            @RequestParam(defaultValue="false") boolean acceptSqlServerEula) throws IOException {
        var result=acceptSqlServerEula ? projects.run(action,directory,manifest,framework,service,true)
            : projects.run(action,directory,manifest,framework,service);
        var response=ResponseEntity.ok();
        if(result.filename()!=null) response.header("X-PortKit-File",result.filename());
        if(result.containerId()!=null) {
            response.header("X-PortKit-Id",result.containerId());
            response.header("X-PortKit-Port",result.port());
        }
        return response.body(result.text());
    }

    @ExceptionHandler({IllegalArgumentException.class,IllegalStateException.class})
    ResponseEntity<String> error(RuntimeException ex) {
        return ResponseEntity.status(ex instanceof IllegalArgumentException?400:409).body(ex.getMessage());
    }

    @ExceptionHandler(IOException.class)
    ResponseEntity<String> ioError() {
        return ResponseEntity.badRequest().body("Cannot access project directory.");
    }
}
