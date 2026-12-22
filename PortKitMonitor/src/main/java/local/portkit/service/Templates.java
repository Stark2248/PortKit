package local.portkit.service;

import local.portkit.model.ServerRequest;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.springframework.core.io.ClassPathResource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.List;
import java.util.stream.Collectors;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.Yaml;

final class Templates {
    private static final Map<String,String> FILES=Map.of(
        "env",".env.portkit", "spring-boot","application-portkit.properties",
        "django","portkit_settings.py", "express","portkit-clients.mjs");

    private static String render(String service,String template,int port) {
        var resource=new ClassPathResource("templates/"+service+"/"+template);
        try {
            return resource.getContentAsString(StandardCharsets.UTF_8)
                .replace("\r\n","\n").stripTrailing().replace("{{port}}",Integer.toString(port));
        } catch(IOException e) {
            throw new IllegalStateException("Missing PortKit template: "+template,e);
        }
    }

    static String compose(ServerRequest request) {
        ServiceCatalog.spec(request);
        return render(request.service(),"compose.json",request.port());
    }

    static String compose(List<ServerRequest> requests,ObjectMapper json) {
        var config=json.createObjectNode();
        var services=config.putObject("services");
        var volumes=config.putObject("volumes");
        for(var request:requests) {
            try {
                var part=json.readTree(compose(request));
                if("sqlserver".equals(request.service()) && request.acceptSqlServerEula())
                    ((ObjectNode)part.at("/services/sqlserver/environment")).put("ACCEPT_EULA","Y");
                services.setAll((ObjectNode)part.get("services"));
                volumes.setAll((ObjectNode)part.get("volumes"));
            } catch(IOException ex) { throw new IllegalStateException("Invalid Compose template.",ex); }
        }
        // The volume may outlive its container after "down" or "drop and keep data".
        volumes.forEach(volume -> ((ObjectNode)volume).putObject("labels").put("io.portkit.managed","true"));
        return config.toString();
    }

    static ObjectNode kit(List<ServerRequest> requests) {
        if(requests.getFirst().framework().equals("spring-boot-yml")) return yaml(requests);
        var first=kit(requests.getFirst());
        if(requests.size()==1) return first;
        String joined=requests.stream().map(Templates::kit).map(k->k.get("text").asText())
            .collect(Collectors.joining("\n\n"));
        return first.put("text",joined);
    }

    static ObjectNode kit(ServerRequest request) {
        ServiceCatalog.spec(request);
        if(request.framework().equals("spring-boot-yml")) return yaml(List.of(request));
        String service=request.service();
        String framework=request.framework();
        String text=render(service.equals("pgvector")?"postgres":service,framework+".txt",request.port());
        if(framework.equals("env")) text="# "+service+"\n"+text;
        return JsonNodeFactory.instance.objectNode().put("file",FILES.get(framework)).put("text",text);
    }

    // Share every setting and dependency with the .properties kit.
    private static ObjectNode yaml(List<ServerRequest> requests) {
        var comments=new LinkedHashSet<String>();
        var root=new LinkedHashMap<String,Object>();
        for(var request:requests) {
            var properties=kit(new ServerRequest(request.service(),request.port(),"spring-boot"));
            for(String line:properties.get("text").asText().lines().toList()) {
                if(line.startsWith("#")) comments.add(line);
                else if(!line.isBlank()) {
                    var pair=line.split("=",2);
                    insert(root,pair[0],pair[1]);
                }
            }
        }
        var options=new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        String text=String.join("\n",comments)+"\n\n"+new Yaml(options).dump(root).stripTrailing();
        return JsonNodeFactory.instance.objectNode().put("file","application-portkit.yml").put("text",text);
    }

    @SuppressWarnings("unchecked")
    private static void insert(Map<String,Object> parent,String key,String value) {
        int dot=key.indexOf('.');
        if(dot<0) parent.put(key,value);
        else {
            var branch=parent.computeIfAbsent(key.substring(0,dot),k->new LinkedHashMap<String,Object>());
            insert((Map<String,Object>)branch,key.substring(dot+1),value);
        }
    }
}
