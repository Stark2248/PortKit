package local.portkit.service;

import local.portkit.model.ServerRequest;
import local.portkit.model.CustomImageRequest;
import local.portkit.platform.HostPlatform;
import local.portkit.integration.DockerClient;
import local.portkit.integration.PullProgress;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Autowired;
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
    private final VolumePaths paths;
    private final ConsolePorts consoles;
    ProvisioningService(ServerService engine,DockerClient docker,ObjectMapper json) {
        this(engine,docker,json,new VolumePaths(json,null),new ConsolePorts(json,null));
    }
    @Autowired ProvisioningService(ServerService engine,DockerClient docker,ObjectMapper json,VolumePaths paths,ConsolePorts consoles) {
        this.consoles=consoles;
        this.engine=engine;
        this.docker=docker;
        this.json=json;
        this.paths=paths;
    }

    public Map<String,Object> catalog() {
        var host=HostPlatform.current();
        return Map.of("services",ServiceCatalog.SERVICES,"frameworks",ServiceCatalog.FRAMEWORKS,
            "versions",ServiceCatalog.VERSIONS,
            "platform",host.label,"launcher",Boolean.getBoolean("portkit.installed")
                ? "PortKit Monitor" : host.launcher+" in the PortKitMonitor folder");
    }

    private static final Path PROJECTS=Path.of("projects").toAbsolutePath();

    private static void validate(ServerRequest request) {
        ServiceCatalog.defaultPort(request);
        if("custom".equals(request.service())) throw new IllegalArgumentException("Choose Run custom image for this server.");
    }

    public JsonNode kit(ServerRequest request) {
        validate(request);
        if(request.port()==null)
            request=new PortAllocator(engine.rows(),null).allocate(request,PROJECTS);
        return Templates.kit(request).put("port",request.port().intValue());
    }

    public JsonNode create(ServerRequest request) {
        return create(request,null);
    }

    /** One kit for every PortKit server in a project folder. */
    public JsonNode projectKit(String dir,String framework) {
        var requests=new ArrayList<ServerRequest>();
        for(var row:engine.rows()) if(dir!=null && dir.equals(row.path("dir").asText()))
            requests.add(new ServerRequest(ServerService.spec(row),row.path("port").asInt(),framework));
        if(requests.isEmpty()) throw new IllegalArgumentException("This project has no servers. Refresh the dashboard.");
        requests.forEach(ServiceCatalog::defaultPort);
        return Templates.kit(requests);
    }

    /** One kit for the managed PortKit servers assigned to a workspace. */
    public JsonNode workspaceKit(List<String> serverIds,String framework) {
        var ids=new HashSet<>(serverIds);
        var requests=new ArrayList<ServerRequest>();
        for(var row:engine.rows()) {
            if(!ids.contains(row.path("id").asText())) continue;
            if("custom".equals(row.path("service").asText())) continue;
            requests.add(new ServerRequest(ServerService.spec(row),row.path("port").asInt(),framework));
        }
        if(requests.isEmpty()) throw new IllegalArgumentException("This workspace has no managed servers to build a connection kit.");
        requests.forEach(ServiceCatalog::defaultPort);
        return Templates.kit(requests);
    }

    public JsonNode create(ServerRequest request,UUID id) {
        validate(request);
        return provisioning(id,rows->{
            var selected=new PortAllocator(rows,null).allocate(request,PROJECTS);
            Path dir=PROJECTS.resolve(selected.service()+"-"+selected.port());
            start(dir,List.of(selected),false,id,rows,null,"");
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

    List<ServerRequest> up(Path dir,List<ServerRequest> requests,CustomImageRequest custom,String scrape) {
        var image=custom==null?null:CustomImage.validate(custom);
        return provisioning(null,rows->{
            var selected=new PortAllocator(rows,dir).project(requests);
            start(dir,selected,true,null,rows,image,scrape);
            return selected;
        });
    }

    String compose(Path dir,List<ServerRequest> requests,CustomImage custom,String scrape) {
        return Templates.compose(requests,json,custom,scrape,console->consoles.port(dir.toString(),console));
    }

    /** Refuses to leave a project's data behind in a volume made by another version. */
    private void checkVersions(Path dir,List<ServerRequest> requests) {
        String project=DockerClient.project(dir.toString());
        String found=docker.call("volume","ls","-q","--filter","label=com.docker.compose.project="+project);
        if(found==null) return;
        var names=new HashSet<>(found.lines().toList());
        for(var request:requests) {
            String base=ServiceCatalog.base(request.service()),wanted=ServiceCatalog.volumePart(request.service());
            for(String part:ServiceCatalog.volumeParts(base)) {
                if(part.equals(wanted) || !names.contains(project+"_"+part)) continue;
                throw new IllegalStateException("This project already has "+base+" data from "
                    +(part.equals(base)?"the default version":"version "+part.substring(base.length()+1))
                    +". Versions cannot share data. Use a new project folder, or drop the old server with its data first.");
            }
        }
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

    private void start(Path dir,List<ServerRequest> requests,boolean allowExisting,UUID id,JsonNode rows,
                       CustomImage custom,String scrape) {
        boolean known=false;
        for(var row:rows) if(dir.toString().equals(row.path("dir").asText())) {
            engine.requireFree(row.path("id").asText());
            known=true;
        }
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
                    || !ServiceCatalog.base(request.service()).equals(row.path("service").asText()))
                    throw new IllegalStateException("A PortKit server already uses port "+request.port()+". Leave the port blank for automatic allocation.");
                running="running".equals(row.path("state").asText());
            }
            if(!running && !PortAllocator.available(request.port()))
                throw new IllegalStateException("Port "+request.port()+" is unavailable. Choose another port or leave it blank.");
        }
        if(allowExisting) checkVersions(dir,requests);
        boolean fresh=!allowExisting && !Files.exists(dir.resolve("portkit.json"),LinkOption.NOFOLLOW_LINKS);
        if(!allowExisting) dir=saveProject(dir,requests.getFirst());
        paths.remember(dir.toString());
        // Nothing of ours can hold these ports yet, so replace any that another program has taken.
        if(!known) consoles.release(dir.toString());
        try {
            docker.compose(dir,compose(dir,requests,custom,scrape),"up",event->active=new Active(id,event));
        } catch(IllegalStateException e) {
            if(fresh) releaseFolder(dir,requests.getFirst());
            throw e;
        }
        engine.refresh();
    }

    // A failed first start must not reserve its port forever. Keep the folder once Docker has made anything.
    private void releaseFolder(Path dir,ServerRequest request) {
        try {
            String label="label=com.docker.compose.project="+DockerClient.project(dir.toString());
            if(docker.call("ps","-aq","--filter",label).isBlank() && docker.call("volume","ls","-q","--filter",label).isBlank())
                ProjectFolders.cleanup(dir,json,request.service(),Integer.toString(request.port()));
        } catch(IllegalStateException ignored) { /* Unknown state: keep the reservation. */ }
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
            paths.remember(dir.toString());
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
