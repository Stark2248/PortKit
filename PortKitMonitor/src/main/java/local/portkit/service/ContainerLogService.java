package local.portkit.service;

import local.portkit.integration.DockerLogs;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.Semaphore;

@Service
public class ContainerLogService {
    private final ServerService servers;
    private final DockerLogs logs;
    private final Semaphore slots=new Semaphore(8);

    ContainerLogService(ServerService servers,DockerLogs logs) {
        this.servers=servers;
        this.logs=logs;
    }

    public record Batch(String state,List<String> lines) {}
    public interface Sink { void send(Batch batch) throws IOException; }

    public void stream(String id,Sink sink) throws IOException { stream(id,true,sink); }

    public void stream(String id,boolean live,Sink sink) throws IOException {
        if(!id.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Invalid server ID.");
        if(!slots.tryAcquire()) throw new IllegalStateException("Close another log viewer and try again.");
        try {
            var row=servers.list().get(id);
            if(row==null) throw new IllegalArgumentException("This PortKit server no longer exists. Refresh the dashboard.");
            boolean follow=live && "running".equals(row.path("state").asText());
            String mode=follow?"live":"history";
            sink.send(new Batch(mode,List.of()));
            logs.read(id,follow,lines->sink.send(new Batch(mode,lines)));
            sink.send(new Batch(follow?"ended":"history",List.of()));
        } finally { slots.release(); }
    }
}
