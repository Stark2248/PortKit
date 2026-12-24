package local.portkit.service;

import com.fasterxml.jackson.databind.*;
import local.portkit.integration.DockerClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import java.nio.file.Path;
import java.util.*;

/** Remembers each server's auto-stop choice across monitor restarts. */
@Component
final class AutoStopSettings {
    static final Set<Integer> ALLOWED=Set.of(30,60,240,480);
    private final StateFile file;
    private final Map<String,Integer> choices=new LinkedHashMap<>();

    @Autowired AutoStopSettings(ObjectMapper json) { this(json,Path.of("portkit-autostop.json")); }
    AutoStopSettings(ObjectMapper json,Path path) {
        file=new StateFile(json,path);
        file.load().forEach((k,v)->{
            if(k instanceof String key && key.matches("portkit-[0-9a-f]{12}:[a-z0-9_.-]+")
                && v instanceof Number n && ALLOWED.contains(n.intValue())) choices.put(key,n.intValue());
        });
    }

    private static String key(JsonNode row) {
        return DockerClient.project(row.path("dir").asText())+":"+ServiceCatalog.volumePart(row);
    }

    synchronized int minutes(JsonNode row) { return choices.getOrDefault(key(row),60); }
    synchronized boolean enabled(JsonNode row) { return choices.containsKey(key(row)); }

    synchronized void set(JsonNode row,int minutes) {
        if(!ALLOWED.contains(minutes)) throw new IllegalArgumentException("Choose 30 minutes, 1, 4 or 8 hours.");
        choices.put(key(row),minutes);
        file.save(choices);
    }

    synchronized void remove(JsonNode row) {
        if(choices.remove(key(row))!=null) file.save(choices);
    }
}
