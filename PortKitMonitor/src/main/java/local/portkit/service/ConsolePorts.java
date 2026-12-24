package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.integration.DockerClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import java.nio.file.Path;
import java.util.*;

/** Picks once, and remembers, a loopback port for each web console in a project. */
@Component
final class ConsolePorts {
    static final int BASE=18000,RANGE=2000;
    private final StateFile file;
    private final Map<String,Integer> saved=new LinkedHashMap<>();

    @Autowired ConsolePorts(ObjectMapper json) { this(json,Path.of("portkit-console-ports.json")); }
    ConsolePorts(ObjectMapper json,Path path) {
        file=new StateFile(json,path);
        file.load().forEach((k,v)->{
            if(k instanceof String key && key.matches("portkit-[0-9a-f]{12}:[a-z0-9-]+")
                && v instanceof Number n && n.intValue()>=BASE && n.intValue()<BASE+RANGE) saved.put(key,n.intValue());
        });
    }

    synchronized int port(String dir,String console) {
        String id=DockerClient.project(dir)+":"+console;
        Integer known=saved.get(id);
        if(known!=null) return known;
        int seed=Math.floorMod(id.hashCode(),RANGE);
        for(int i=0;i<RANGE;i++) {
            int port=BASE+(seed+i)%RANGE;
            if(!saved.containsValue(port) && PortAllocator.available(port)) {
                saved.put(id,port);
                file.save(saved);
                return port;
            }
        }
        throw new IllegalStateException("No free local port is available for the web console.");
    }

    /** After a failed start, the next attempt picks new ports for any that another program took. */
    synchronized void release(String dir) {
        String prefix=DockerClient.project(dir)+":";
        if(saved.entrySet().removeIf(e->e.getKey().startsWith(prefix) && !PortAllocator.available(e.getValue()))) file.save(saved);
    }
}
