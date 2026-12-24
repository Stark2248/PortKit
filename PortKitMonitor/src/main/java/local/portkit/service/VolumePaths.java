package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.integration.DockerClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import java.nio.file.Path;
import java.util.*;

/** Volume names only carry a hash of the project path, so the monitor keeps the mapping. */
@Component
final class VolumePaths {
    private final StateFile file;
    private final Map<String,String> paths=new LinkedHashMap<>();

    @Autowired VolumePaths(ObjectMapper json) { this(json,Path.of("portkit-volumes.json")); }
    VolumePaths(ObjectMapper json,Path path) {
        file=new StateFile(json,path);
        file.load().forEach((k,v)->{
            // The hash proves that the saved path belongs to this project.
            if(k instanceof String key && v instanceof String dir && key.equals(DockerClient.project(dir))) paths.put(key,dir);
        });
    }

    synchronized void remember(String dir) {
        if(!dir.equals(paths.put(DockerClient.project(dir),dir))) file.save(paths);
    }

    /** Empty when the project was created before PortKit kept this mapping. */
    synchronized String path(String project) { return paths.getOrDefault(project,""); }
}
