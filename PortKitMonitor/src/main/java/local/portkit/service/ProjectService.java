package local.portkit.service;

import local.portkit.integration.DockerClient;
import local.portkit.model.ProjectResult;
import local.portkit.model.ServerRequest;
import local.portkit.model.CustomImageRequest;
import com.fasterxml.jackson.databind.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

@Service
public class ProjectService {
    private static final Pattern SPEC=Pattern.compile("[a-z]+(@[A-Za-z0-9._-]+)?(:[0-9]{1,5})?");
    public record Manifest(List<ServerRequest> requests,CustomImageRequest custom,String scrape) {
        CustomImage image() { return custom==null?null:CustomImage.validate(custom); }
    }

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
        return parseManifest(manifest,framework).requests();
    }

    static Manifest parseManifest(JsonNode manifest,String framework) {
        if(manifest==null || manifest.isNull())
            throw new IllegalArgumentException("Expected a nonempty JSON array of service names.");
        JsonNode specs=manifest;
        CustomImageRequest custom=null;
        String scrape="";
        if(manifest.isObject()) {
            if(manifest.path("formatVersion").asInt()!=2)
                throw new IllegalArgumentException("Unsupported portkit.json formatVersion. Use 2 or a plain array.");
            specs=manifest.path("services");
            if(manifest.has("custom")) {
                var c=manifest.get("custom");
                if(!c.isObject()) throw new IllegalArgumentException("Custom image settings must be an object.");
                custom=new CustomImageRequest(
                    c.path("repository").asText(""),c.path("tag").asText(""),
                    c.path("containerPort").asInt(),c.has("port")?c.path("port").asInt():null,true,
                    c.has("environment")?jsonTextMap(c.get("environment")):null,
                    c.path("volumeName").asText(""),c.path("volumePath").asText(""),
                    c.has("command")?jsonTextList(c.get("command")):null);
                try { CustomImage.validate(custom); }
                catch(IllegalArgumentException e) { throw new IllegalArgumentException("Invalid custom image settings: "+e.getMessage()); }
            }
            if(manifest.has("monitoring")) {
                scrape=manifest.at("/monitoring/scrape").asText("");
                if(!scrape.isEmpty() && !Templates.SCRAPE.matcher(scrape).matches())
                    throw new IllegalArgumentException("Monitoring scrape target must be 127.0.0.1:<port> or host.docker.internal:<port>.");
            }
        }
        if(!specs.isArray() || specs.isEmpty())
            throw new IllegalArgumentException("Expected a nonempty JSON array of service names.");
        var names=new HashSet<String>();
        var ports=new HashSet<Integer>();
        var requests=new ArrayList<ServerRequest>();
        for(var value:specs) {
            if(!value.isTextual() || !SPEC.matcher(value.asText()).matches())
                throw new IllegalArgumentException("Use service names with an optional @version and :port.");
            String[] parts=value.asText().split(":",2);
            Integer port=parts.length==2?Integer.valueOf(parts[1]):null;
            if(port!=null && (port<1 || port>65535))
                throw new IllegalArgumentException("Ports must be between 1 and 65535.");
            if(port==null && custom!=null && parts[0].equals("custom")) port=custom.port();
            var request=new ServerRequest(parts[0],port,framework);
            ServiceCatalog.defaultPort(request);
            String base=ServiceCatalog.base(request.service());
            if(!names.add(base)) throw new IllegalArgumentException("Duplicate service: "+base);
            if(port!=null && !ports.add(port)) throw new IllegalArgumentException("Duplicate port: "+port);
            if(names.stream().filter(Set.of("postgres","pgvector","oracle","mysql","sqlserver")::contains).count()>1)
                throw new IllegalArgumentException("Choose one primary SQL database per project. Use another project for a second database.");
            if(base.equals("custom")) {
                if(custom==null) throw new IllegalArgumentException("Custom services need a custom image object in portkit.json.");
                if(port!=null && custom.port()!=null && !port.equals(custom.port()))
                    throw new IllegalArgumentException("Custom service port does not match the custom image port.");
            }
            requests.add(request);
        }
        if(custom!=null && requests.stream().noneMatch(r->ServiceCatalog.base(r.service()).equals("custom")))
            throw new IllegalArgumentException("Custom image settings need \"custom\" in services.");
        return new Manifest(requests,custom,scrape);
    }

    private static Map<String,String> jsonTextMap(JsonNode node) {
        if(!node.isObject()) throw new IllegalArgumentException("Environment must be an object.");
        var map=new LinkedHashMap<String,String>();
        node.fields().forEachRemaining(e->{
            if(!e.getValue().isTextual()) throw new IllegalArgumentException("Environment values must be strings.");
            map.put(e.getKey(),e.getValue().asText());
        });
        return map;
    }

    private static List<String> jsonTextList(JsonNode node) {
        if(!node.isArray()) throw new IllegalArgumentException("Command must be an array of strings.");
        var list=new ArrayList<String>();
        for(var value:node) {
            if(!value.isTextual()) throw new IllegalArgumentException("Command arguments must be strings.");
            list.add(value.asText());
        }
        return list;
    }

    private JsonNode read(String text) {
        try { return json.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(text); }
        catch(IOException e) { throw new IllegalArgumentException("Invalid portkit.json."); }
    }

    // Only the client writes files. Validate the requested manifest before it is saved.
    public String manifest(List<String> specs, String existing) {
        return manifest(specs,existing,null,null);
    }

    // Service names are checked before the custom image settings are attached.
    private List<ServerRequest> requested(JsonNode specs,String custom) {
        if(!specs.isArray() || !specs.valueStream().anyMatch(v->v.asText().split(":",2)[0].equals("custom"))) return parse(specs,"env");
        if(custom==null || custom.isBlank())
            throw new IllegalArgumentException("Provide the image settings for a custom service with --custom FILE.");
        var object=json.createObjectNode().put("formatVersion",2);
        object.set("services",specs);
        object.set("custom",read(custom));
        return parse(object,"env");
    }

    public String manifest(List<String> specs,String existing,String custom,String scrape) {
        JsonNode expected=json.valueToTree(specs);
        var requests=requested(expected,custom);
        if(existing!=null) {
            var saved=read(existing);
            var configured=parseManifest(saved,"env").requests();
            boolean matches=configured.size()==requests.size();
            for(int i=0;matches && i<requests.size();i++) {
                var input=requests.get(i);
                var prior=configured.get(i);
                matches=input.service().equals(prior.service()) && (input.port()==null || input.port().equals(prior.port()));
            }
            if(matches) return saved.toPrettyString();
            throw new IllegalArgumentException("Edit portkit.json to change services, then run up without service names.");
        }
        if(requests.stream().anyMatch(r->r.port()==null)) {
            var selected=new PortAllocator(engine.refresh(),null).project(requests);
            expected=json.valueToTree(selected.stream().map(ServiceCatalog::spec).toList());
        }
        boolean plain=(custom==null || custom.isBlank()) && (scrape==null || scrape.isBlank());
        // The plain list stays the default, so older PortKit versions can still read it.
        if(plain) return expected.toPrettyString();
        var object=json.createObjectNode().put("formatVersion",2);
        object.set("services",expected);
        if(custom!=null && !custom.isBlank()) {
            try { object.set("custom",read(custom)); }
            catch(IllegalArgumentException e) { throw new IllegalArgumentException("The --custom file must contain valid JSON."); }
        }
        if(scrape!=null && !scrape.isBlank()) object.putObject("monitoring").put("scrape",scrape.strip());
        parseManifest(object,"env");
        return object.toPrettyString();
    }

    public ProjectResult run(String action, String directory, String manifest,
                             String framework, String service) throws IOException {
        return run(action,directory,manifest,framework,service,false);
    }

    public ProjectResult run(String action,String directory,String manifest,String framework,String service,
                             boolean acceptSqlServerEula) throws IOException {
        var parsed=parseManifest(read(manifest),framework);
        var requested=parsed.requests();
        if(!directory.matches("(?s).+") || directory.startsWith("\\\\") || directory.startsWith("//"))
            throw new IllegalArgumentException("Choose a local directory.");
        Path dir=Path.of(directory).toRealPath();
        if(!Files.isDirectory(dir)) throw new IllegalArgumentException("Invalid project directory.");
        // Older or hand-written manifests can still contain unnumbered services.
        var requests=!action.equals("up") && requested.stream().anyMatch(r->r.port()==null)
            ? new PortAllocator(engine.rows(),dir).project(requested) : requested;
        if(!service.isEmpty() && requests.stream().noneMatch(r->ServiceCatalog.base(r.service()).equals(service)))
            throw new IllegalArgumentException("Service is not configured in this project.");
        if(action.equals("kit")) {
            var kit=Templates.kit(requests.stream().filter(r->service.isEmpty() || ServiceCatalog.base(r.service()).equals(service)).toList());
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
            if(acceptSqlServerEula) requests=requests.stream().map(r->"sqlserver".equals(ServiceCatalog.base(r.service()))
                ? new ServerRequest(r.service(),r.port(),r.framework(),true) : r).toList();
            var selected=provisioner.up(dir,requests,parsed.custom(),parsed.scrape());
            return ProjectResult.output(Templates.kit(selected).get("text").asText());
        }
        if(action.equals("export"))
            return new ProjectResult(Templates.export(requests,json,parsed.image(),parsed.scrape()),"compose.portkit.yml",null,null);
        String compose=provisioner.compose(dir,requests,parsed.image(),parsed.scrape());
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

    /** Starts a dashboard or CLI project again on the volume it left behind. */
    void recreate(String directory) {
        try {
            Path dir=Path.of(directory).toRealPath();
            if(!dir.toString().equals(directory)) throw new IOException("moved");
            var saved=parseManifest(read(Files.readString(dir.resolve("portkit.json"))),"env");
            provisioner.up(dir,saved.requests(),saved.custom(),saved.scrape());
        } catch(IOException e) {
            throw new IllegalStateException("The project folder for this data no longer has a portkit.json. Nothing was changed.");
        }
    }
}
