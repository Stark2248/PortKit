package local.portkit.service;

import local.portkit.model.ServerRequest;
import local.portkit.model.CustomImageRequest;
import local.portkit.platform.HostPlatform;
import local.portkit.integration.DockerClient;
import local.portkit.integration.PullProgress;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Service;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.atomic.AtomicBoolean;

@Service
public class ProvisioningService {
    private final ServerService engine;
    private final AtomicBoolean creating=new AtomicBoolean();
    private record Active(UUID id, PullProgress progress) {}
    private volatile Active active;

    public PullProgress progress(UUID id) {
        var current=active;
        return current!=null && id.equals(current.id()) ? current.progress() : PullProgress.stage("idle");
    }
    private final DockerClient docker;
    private final ObjectMapper json;
    ProvisioningService(ServerService engine,DockerClient docker,ObjectMapper json) {
        this.engine=engine;
        this.docker=docker;
        this.json=json;
    }

    public Map<String,Object> catalog() {
        var host=HostPlatform.current();
        return Map.of("services",ServiceCatalog.SERVICES,"frameworks",ServiceCatalog.FRAMEWORKS,
            "platform",host.label,"launcher",Boolean.getBoolean("portkit.installed")
                ? "PortKit Monitor" : host.launcher+" in the PortKitMonitor folder");
    }

    private static final Path PROJECTS=Path.of("projects").toAbsolutePath();

    public JsonNode kit(ServerRequest request) {
        ServiceCatalog.defaultPort(request);
        if(request.port()==null)
            request=new PortAllocator(engine.rows(),null).allocate(request,PROJECTS);
        return Templates.kit(request).put("port",request.port().intValue());
    }

    public JsonNode create(ServerRequest request) {
        return create(request,null);
    }

    public JsonNode create(ServerRequest request,UUID id) {
        ServiceCatalog.defaultPort(request);
        return provisioning(id,rows->{
            var selected=new PortAllocator(rows,null).allocate(request,PROJECTS);
            Path dir=PROJECTS.resolve(selected.service()+"-"+selected.port());
            start(dir,List.of(selected),false,id,rows);
            return kit(selected);
        });
    }

    private Path saveProject(Path dir,ServerRequest request) {
        String spec=ServiceCatalog.spec(request);
        try {
            Path root=PROJECTS;
            Files.createDirectories(root);
            if(Files.isSymbolicLink(root) || Files.isSymbolicLink(dir) || Files.isSymbolicLink(dir.resolve("portkit.json")))
                throw new IllegalStateException("Choose a different port. The project path is linked.");
            Files.createDirectories(dir);
            Path manifest=dir.resolve("portkit.json");
            var expected=json.createArrayNode().add(spec);
            try {
                Files.writeString(manifest,expected.toString(),StandardOpenOption.CREATE_NEW);
            } catch(FileAlreadyExistsException ex) {
                if(!expected.equals(json.readTree(Files.readString(manifest))))
                    throw new IllegalStateException("Existing project settings differ. Select a different port.");
            }
            return dir.toRealPath();
        } catch(IOException ex) {
            throw new IllegalStateException("Could not create a local project. Check project files and folder permissions.");
        }
    }

    List<ServerRequest> up(Path dir,List<ServerRequest> requests,boolean allowExisting) {
        return provisioning(null,rows->{
            var selected=new PortAllocator(rows,dir).project(requests);
            start(dir,selected,allowExisting,null,rows);
            return selected;
        });
    }

    private <T> T provisioning(UUID id,java.util.function.Function<JsonNode,T> task) {
        if(!creating.compareAndSet(false,true)) throw new IllegalStateException("Another server is starting. Try again shortly.");
        try {
            active=new Active(id,PullProgress.stage("checking"));
            return task.apply(engine.refresh());
        } finally {
            active=null;
            creating.set(false);
        }
    }

    private void start(Path dir,List<ServerRequest> requests,boolean allowExisting,UUID id,JsonNode rows) {
        for(var request:requests) {
            if("sqlserver".equals(request.service())) {
                if(!request.acceptSqlServerEula())
                    throw new IllegalArgumentException("Review the SQL Server Developer license and explicitly accept it in New server or with --accept-sqlserver-eula.");
                if(!docker.call("version","--format","{{.Server.Os}}/{{.Server.Arch}}").equals("linux/amd64"))
                    throw new IllegalStateException("SQL Server Developer requires a Linux x86-64 Docker engine.");
            }
            boolean running=false;
            for(var row:rows) {
                if(row.path("port").asInt()!=request.port()) continue;
                if(!allowExisting || !dir.toString().equals(row.path("dir").asText())
                    || !request.service().equals(row.path("service").asText()))
                    throw new IllegalStateException("A PortKit server already uses port "+request.port()+". Leave the port blank for automatic allocation.");
                running="running".equals(row.path("state").asText());
            }
            if(!running && !PortAllocator.available(request.port()))
                throw new IllegalStateException("Port "+request.port()+" is unavailable. Choose another port or leave it blank.");
        }
        if(!allowExisting) dir=saveProject(dir,requests.getFirst());
        docker.compose(dir,Templates.compose(requests,json),"up",event->active=new Active(id,event));
        engine.refresh();
    }

    public JsonNode custom(CustomImageRequest request,UUID id) {
        var image=CustomImage.validate(request);
        return provisioning(id,rows->{
            int port=new PortAllocator(rows,null).custom(request.port(),image.containerPort());
            Path dir;
            try {
                Files.createDirectories(PROJECTS);
                if(Files.isSymbolicLink(PROJECTS)) throw new IOException();
                // Each custom container owns an isolated Compose project, even when a port is reused.
                dir=Files.createTempDirectory(PROJECTS,"custom-"+port+"-").toRealPath();
            } catch(IOException e) {
                throw new IllegalStateException("Cannot create a custom project. Check the projects folder.");
            }
            try {
                docker.compose(dir,image.compose(port),"up",event->active=new Active(id,event));
            } catch(IllegalStateException e) {
                throw new IllegalStateException(e.getMessage()+" Check the image tag and startup requirements. If a container appears, open Logs.",e);
            } finally {
                try { Files.deleteIfExists(dir); } catch(IOException ignored) { /* only empty working directories */ }
            }
            for(var row:engine.refresh()) {
                if(dir.toString().equals(row.path("dir").asText()) && "custom".equals(row.path("service").asText())) {
                    if("running".equals(row.path("state").asText())) return row;
                    throw new IllegalStateException("The container exited. Open Logs and check the image's startup requirements.");
                }
            }
            throw new IllegalStateException("Docker did not report the new server. Refresh the dashboard.");
        });
    }
}
