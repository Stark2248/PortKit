package local.portkit.service;

import com.fasterxml.jackson.databind.node.ArrayNode;
import jakarta.annotation.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import java.io.*;
import java.nio.file.*;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Holds data files between Docker and the browser or CLI. They contain database contents, so they never stay long. */
@Service
public class TransferService {
    static final Duration LIFETIME=Duration.ofHours(1);
    private static final String PREFIX="portkit-transfer-";
    public record Export(String token,String file,long size) {}
    private record Ready(Path path,String file,Instant expires) {}
    private final SnapshotService snapshots;
    private final Path folder;
    private final Map<String,Ready> ready=new ConcurrentHashMap<>();
    Clock clock=Clock.systemUTC();

    @Autowired TransferService(SnapshotService snapshots) { this(snapshots,Path.of("transfers").toAbsolutePath()); }

    TransferService(SnapshotService snapshots,Path folder) {
        this.snapshots=snapshots;
        this.folder=folder;
    }

    // Also removes files that a crash left behind.
    @PostConstruct @PreDestroy void clear() {
        ready.clear();
        if(!Files.isDirectory(folder,LinkOption.NOFOLLOW_LINKS)) return;
        try(var files=Files.newDirectoryStream(folder,PREFIX+"*")) { for(Path file:files) Files.deleteIfExists(file); }
        catch(IOException ignored) { /* The next start tries again. */ }
    }

    private Path create() throws IOException {
        Files.createDirectories(folder);
        // Only the current user can read temporary files.
        return Files.createTempFile(folder,PREFIX,".tar.gz");
    }

    private void expire() {
        for(String token:ready.keySet()) if(ready.get(token) instanceof Ready item && item.expires.isBefore(clock.instant())) discard(token);
    }

    public Export export(String id) throws IOException {
        expire();
        Path path=create();
        try {
            String file=snapshots.export(id,path);
            String token=HexFormat.of().formatHex(new SecureRandom().generateSeed(16));
            ready.put(token,new Ready(path,file,clock.instant().plus(LIFETIME)));
            return new Export(token,file,Files.size(path));
        } catch(IOException|RuntimeException e) {
            Files.deleteIfExists(path);
            throw e;
        }
    }

    public Export find(String token) throws IOException {
        expire();
        var item=ready.get(token);
        if(item==null) throw new IllegalArgumentException("This export has expired. Export the data again.");
        return new Export(token,item.file,Files.size(item.path));
    }

    /** Sends the file and removes it once it arrived completely. An interrupted download can be repeated. */
    public void send(String token,OutputStream output) throws IOException {
        find(token);
        Files.copy(ready.get(token).path,output);
        output.flush();
        discard(token);
    }

    private void discard(String token) {
        var item=ready.remove(token);
        if(item!=null) try { Files.deleteIfExists(item.path); }
        catch(IOException ignored) { /* Removed at the next start. */ }
    }

    public ArrayNode load(String id,InputStream input,String typedPort,boolean keep) throws IOException {
        Path path=create();
        try {
            Files.copy(input,path,StandardCopyOption.REPLACE_EXISTING);
            return snapshots.load(id,path,typedPort,keep);
        } finally { Files.deleteIfExists(path); }
    }
}
