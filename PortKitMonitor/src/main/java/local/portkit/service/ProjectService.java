package local.portkit.service;

import local.portkit.integration.DockerClient;
import local.portkit.model.ProjectResult;
import local.portkit.model.ServerRequest;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class ProjectService {
    private final ProvisioningService provisioner;
    private final DockerClient docker;
    private final ServerService engine;
    private final ObjectMapper json;

    ProjectService(ProvisioningService provisioner,DockerClient docker,ServerService engine,ObjectMapper json) {
        this.provisioner=provisioner;
        this.docker=docker;
        this.engine=engine;
        this.json=json;
    }

    static List<ServerRequest> parse(JsonNode manifest,String framework) {
        if(!manifest.isArray() || manifest.isEmpty())
            throw new IllegalArgumentException("Expected a nonempty JSON array of service names.");
        var names=new HashSet<String>();
        var ports=new HashSet<Integer>();
        var requests=new ArrayList<ServerRequest>();
        for(var value:manifest) {
            if(!value.isTextual() || !value.asText().matches("[a-z]+(:[0-9]{1,5})?"))
                throw new IllegalArgumentException("Use service names with an optional :port.");
            String[] parts=value.asText().split(":");
            Integer port=parts.length==2?Integer.valueOf(parts[1]):null;
            var request=new ServerRequest(parts[0],port,framework);
            ServiceCatalog.defaultPort(request);
            if(!names.add(request.service())) throw new IllegalArgumentException("Duplicate service: "+request.service());
            if(port!=null && !ports.add(port)) throw new IllegalArgumentException("Duplicate port: "+port);
            if(names.stream().filter(Set.of("postgres","pgvector","oracle","mysql","sqlserver")::contains).count()>1)
                throw new IllegalArgumentException("Choose one primary SQL database per project. Use another project for a second database.");
            requests.add(request);
        }
        return requests;
    }

    private JsonNode read(String text) {
        try { return json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(text); }
        catch(IOException e) { throw new IllegalArgumentException("Invalid portkit.json."); }
    }

    // Only the client writes files. Validate the requested manifest before it is saved.
    public String manifest(List<String> specs, String existing) {
        JsonNode expected=json.valueToTree(specs);
        var requests=parse(expected,"env");
        if(existing!=null) {
            var saved=read(existing);
            var configured=parse(saved,"env");
            // Repeating "up redis" should reuse a port assigned on the first run.
            boolean matches=configured.size()==requests.size();
            for(int i=0;matches && i<requests.size();i++) {
                var input=requests.get(i);
                var prior=configured.get(i);
                matches=input.service().equals(prior.service()) && (input.port()==null || input.port().equals(prior.port()));
            }
            if(matches) return saved.toPrettyString();
            throw new IllegalArgumentException("Edit portkit.json to change services, then run up without service names.");
        }
        if(requests.stream().noneMatch(r->r.port()==null)) return expected.toPrettyString();
        var selected=new PortAllocator(engine.refresh(),null).project(requests);
        return json.valueToTree(selected.stream().map(ServiceCatalog::spec).toList()).toPrettyString();
    }

    public ProjectResult run(String action, String directory, String manifest,
                             String framework, String service) throws IOException {
        return run(action,directory,manifest,framework,service,false);
    }

    public ProjectResult run(String action,String directory,String manifest,String framework,String service,
                             boolean acceptSqlServerEula) throws IOException {
        var requested=parse(read(manifest),framework);
        if(!directory.matches("(?s).+") || directory.startsWith("\\\\") || directory.startsWith("//"))
            throw new IllegalArgumentException("Choose a local directory.");
        Path dir=Path.of(directory).toRealPath();
        if(!Files.isDirectory(dir)) throw new IllegalArgumentException("Invalid project directory.");
        // Older or hand-written manifests can still contain unnumbered services.
        var requests=!action.equals("up") && requested.stream().anyMatch(r->r.port()==null)
            ? new PortAllocator(engine.rows(),dir).project(requested) : requested;
        if(!service.isEmpty() && requests.stream().noneMatch(r->r.service().equals(service)))
            throw new IllegalArgumentException("Service is not configured in this project.");
        if(action.equals("kit")) {
            var kit=Templates.kit(requests.stream().filter(r->service.isEmpty() || r.service().equals(service)).toList());
            return new ProjectResult(kit.get("text").asText(),kit.get("file").asText(),null,null);
        }
        if(action.equals("start") || action.equals("stop") || action.equals("drop-preview")) {
            for(var row:engine.refresh()) {
                if(dir.toString().equals(row.path("dir").asText()) && service.equals(row.path("service").asText())) {
                    if(action.equals("drop-preview")) {
                        return new ProjectResult(row.get("state").asText(),null,
                            row.get("id").asText(),row.get("port").asText());
                    }
                    engine.action(row.get("id").asText(),action);
                    return ProjectResult.output(service+(action.equals("start")?" started":" stopped"));
                }
            }
            throw new IllegalArgumentException("Container unavailable. Run portkit up first.");
        }
        if(action.equals("up")) {
            if(acceptSqlServerEula) requests=requests.stream().map(r->"sqlserver".equals(r.service())
                ? new ServerRequest(r.service(),r.port(),r.framework(),true) : r).toList();
            var selected=provisioner.up(dir,requests,true);
            return ProjectResult.output(Templates.kit(selected).get("text").asText());
        }
        String compose=Templates.compose(requests,json);
        if(action.equals("down")) {
            synchronized(engine) {
                for(var row:engine.list().values())
                    if(dir.toString().equals(row.path("dir").asText())) KafkaUiService.stopFor(docker,row);
                String result=docker.compose(dir,compose,action);
                engine.refresh();
                return ProjectResult.output(result);
            }
        }
        return ProjectResult.output(docker.compose(dir,compose,action));
    }

}
