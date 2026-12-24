package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.integration.DockerClient;
import local.portkit.model.DropRequest;
import java.io.IOException;
import java.util.*;

/** Standalone, local-only cleanup. No web endpoint or background timers. */
public final class UninstallService {
    private final DockerClient docker;
    private final ObjectMapper json;
    private final ServerService servers;

    public UninstallService() {
        this(new DockerClient(), new ObjectMapper());
    }

    UninstallService(DockerClient docker, ObjectMapper json) {
        this.docker = docker;
        this.json = json;
        servers = new ServerService(json, docker);
    }

    public record Target(String volume, String created, String id, String port, String description) {}

    private void checkLocal() {
        String endpoint = System.getenv("DOCKER_HOST");
        if (endpoint == null || endpoint.isBlank() || System.getenv("DOCKER_CONTEXT") != null)
            endpoint = docker.call("context","inspect","--format","{{.Endpoints.docker.Host}}");
        if (!endpoint.startsWith("unix:///") && !endpoint.startsWith("npipe:////./pipe/"))
            throw new IllegalStateException("Select a local Docker context to remove servers.");
    }

    private Target inspect(String volume, String id, String port, String description) {
        try {
            var info = json.readTree(docker.call("volume","inspect",volume)).path(0);
            var labels = info.path("Labels");
            String project = labels.path("com.docker.compose.project").asText();
            String service = labels.path("com.docker.compose.volume").asText();
            String created = info.path("CreatedAt").asText("");
            if (!project.matches("portkit-[0-9a-f]{12}") || !volume.equals(project+"_"+service)
                    || !volume.equals(info.path("Name").asText()) || created.isBlank()
                    || !(ServiceCatalog.isDataVolume(service)
                        || "true".equals(labels.path("io.portkit.custom-volume").asText()))
                    || (id.isEmpty() && !"true".equals(labels.path("io.portkit.managed").asText())))
                throw new IllegalStateException("Unverified volume. Cleanup cancelled.");
            String users = docker.call("ps","-aq","--no-trunc","--filter","volume="+volume);
            if (!users.equals(id))
                throw new IllegalStateException("Volume is shared or its owner changed: "+volume);
            return new Target(volume,created,id,port,description);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot verify volume "+volume, ex);
        }
    }

    public List<Target> preview() {
        checkLocal();
        var plan = new TreeMap<String,Target>();
        for (var row : servers.list().values()) {
            boolean custom="custom".equals(row.path("service").asText());
            String port = row.path("port").asText();
            if(custom && row.path("volume").asText().isEmpty()) {
                String id=row.path("id").asText();
                plan.put(id,new Target("","",id,port,row.path("image").asText()+" on port "+port+" (container only)"));
                continue;
            }
            String volume = servers.verifiedVolume(row);
            String description = (custom?"Custom image":row.path("service").asText())+" on port "+port
                +" ("+row.path("state").asText()+")";
            plan.put(volume, inspect(volume,row.path("id").asText(),port,description));
        }
        String marked = docker.call("volume","ls","-q","--filter","label=io.portkit.managed=true");
        for (String name : marked.lines().toList()) {
            if (!plan.containsKey(name)) plan.put(name,inspect(name,"","","Detached data"));
        }
        String snapshots = docker.call("volume","ls","-q","--filter","label="+SnapshotService.LABEL+"=true");
        if (snapshots == null) snapshots = "";
        for (String name : snapshots.lines().toList()) {
            if (!plan.containsKey(name)) plan.put(name,inspectSnapshot(name));
        }
        return List.copyOf(plan.values());
    }

    private Target inspectSnapshot(String name) {
        try {
            var info = json.readTree(docker.call("volume","inspect",name)).path(0);
            var labels = info.path("Labels");
            String service = labels.path("io.portkit.snapshot-service").asText();
            if (!"true".equals(labels.path(SnapshotService.LABEL).asText())
                    || !name.equals(info.path("Name").asText())
                    || !name.startsWith("portkit-snap-")
                    || !service.matches(SnapshotService.PART)
                    || !docker.call("ps","-aq","--filter","volume="+name).isBlank())
                throw new IllegalStateException("Unverified snapshot volume. Cleanup cancelled.");
            String description = "Snapshot of "+service+" ("+labels.path("io.portkit.snapshot-name").asText("")+")";
            return new Target(name,info.path("CreatedAt").asText(""),"","",description);
        } catch (IOException ex) {
            throw new IllegalStateException("Cannot verify snapshot volume "+name, ex);
        }
    }

    public void delete(List<Target> approved) {
        if (approved.isEmpty() || !preview().equals(approved))
            throw new IllegalStateException("Docker inventory changed. Review the list again.");
        for (var t : approved) {
            if(t.volume().isEmpty() && !t.id().isEmpty()) {
                servers.drop(t.id(),new DropRequest(true,t.port(),false,""));
                continue;
            }
            var current=t.volume().startsWith("portkit-snap-") && t.id().isEmpty()
                ? inspectSnapshot(t.volume()) : inspect(t.volume(),t.id(),t.port(),t.description());
            if (!t.equals(current))
                throw new IllegalStateException("Volume changed. Cleanup stopped.");
            if (t.id().isEmpty()) docker.call("volume","rm",t.volume());
            else servers.drop(t.id(),new DropRequest(true,t.port(),true,t.port()));
        }
    }
}
