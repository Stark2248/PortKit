package local.portkit.rest;

import local.portkit.service.ImageSearchService;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController
@RequestMapping("/api/images")
class ImageSearchController {
    private final ImageSearchService images;
    ImageSearchController(ImageSearchService images) { this.images=images; }

    record Query(String query,boolean officialOnly) {}

    @PostMapping("/search")
    List<ImageSearchService.Match> search(@RequestBody Query query) {
        return images.search(query.query(),query.officialOnly());
    }

    @PostMapping(value="/search/text",produces=MediaType.TEXT_PLAIN_VALUE)
    String text(@RequestParam String query,@RequestParam(defaultValue="false") boolean officialOnly) {
        var results=images.search(query,officialOnly);
        if(results.isEmpty()) return "No matching Docker Hub repositories.";
        var lines=new StringJoiner("\n");
        for(var result:results) {
            lines.add(result.name()+(result.official()?" [Docker Official Image]":"")+"  "+result.stars()+" stars");
            lines.add("  "+result.url());
            if(result.service()!=null) lines.add("  PortKit setup: portkit up "+result.service()+" ("+result.templateImage()+")");
        }
        return lines.toString();
    }

    @ExceptionHandler({IllegalArgumentException.class,IllegalStateException.class})
    ResponseEntity<?> error(RuntimeException ex,jakarta.servlet.http.HttpServletRequest request) {
        var status=ResponseEntity.status(ex instanceof IllegalArgumentException?400:502);
        if(request.getRequestURI().endsWith("/text")) return status.body(ex.getMessage());
        return status.body(Map.of("error",ex.getMessage()));
    }
}
