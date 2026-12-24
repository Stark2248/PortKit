package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Small JSON map in the monitor's data folder. A null path keeps the values in memory only. */
final class StateFile {
    private final ObjectMapper json;
    private final Path file;

    StateFile(ObjectMapper json,Path file) { this.json=json; this.file=file; }

    Map<?,?> load() {
        if(file==null || !Files.exists(file)) return Map.of();
        try { return json.readValue(Files.readAllBytes(file),Map.class); }
        catch(IOException|RuntimeException e) { return Map.of(); /* A damaged file starts with defaults. */ }
    }

    void save(Map<String,?> values) {
        if(file==null) return;
        Path temp=null;
        try {
            Path target=file.toAbsolutePath();
            Files.createDirectories(target.getParent());
            temp=Files.createTempFile(target.getParent(),"portkit-",".tmp");
            Files.write(temp,json.writeValueAsBytes(values));
            try { Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch(AtomicMoveNotSupportedException e) { Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING); }
        } catch(IOException ignored) { /* The choice still applies until the monitor restarts. */ }
        finally { if(temp!=null) try { Files.deleteIfExists(temp); } catch(IOException ignored) { /* already moved */ } }
    }
}
