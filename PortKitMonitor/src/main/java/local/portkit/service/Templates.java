package local.portkit.service;

import local.portkit.model.ServerRequest;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.core.io.ClassPathResource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.List;
import java.util.function.Function;
import java.util.regex.Pattern;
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
    private static final Pattern CONSOLE=Pattern.compile("127\\.0\\.0\\.1::([0-9]{1,5})");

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
        return render(ServiceCatalog.base(request.service()),"compose.json",request.port());
    }

    static String compose(List<ServerRequest> requests,ObjectMapper json) {
        return compose(requests,json,null,"",null);
    }

    /** consoles returns a fixed host port for a console's container port, or null to let Docker choose. */
    static String compose(List<ServerRequest> requests,ObjectMapper json,CustomImage custom,String scrape,
                          Function<String,Integer> consoles) {
        return render(requests,json,custom,scrape,consoles).toString();
    }

    private static ObjectNode render(List<ServerRequest> requests,ObjectMapper json,CustomImage custom,String scrape,
                                     Function<String,Integer> consoles) {
        var config=json.createObjectNode();
        var services=config.putObject("services");
        var volumes=config.putObject("volumes");
        for(var request:requests) {
            if("custom".equals(request.service())) {
                if(custom==null) throw new IllegalArgumentException("Custom services need a custom image object in portkit.json.");
                custom.addTo(services,volumes,request.port());
                continue;
            }
            String base=ServiceCatalog.base(request.service()),version=ServiceCatalog.version(request.service());
            JsonNode part;
            try { part=json.readTree(compose(request)); }
            catch(IOException ex) { throw new IllegalStateException("Invalid Compose template.",ex); }
            var primary=(ObjectNode)part.path("services").path(base);
            if(!version.isEmpty()) {
                String volume=ServiceCatalog.volumePart(request.service());
                primary.put("image",ServiceCatalog.image(base,version));
                ((ObjectNode)primary.path("labels")).put("io.portkit.volume",volume).put("io.portkit.service-version",version);
                var mounts=(ArrayNode)primary.path("volumes");
                for(int i=0;i<mounts.size();i++)
                    if(mounts.get(i).asText().startsWith(base+":"))
                        mounts.set(i,TextNode.valueOf(volume+mounts.get(i).asText().substring(base.length())));
                var named=(ObjectNode)part.path("volumes");
                named.set(volume,named.remove(base));
            }
            if("sqlserver".equals(base) && request.acceptSqlServerEula())
                ((ObjectNode)primary.path("environment")).put("ACCEPT_EULA","Y");
            if(consoles!=null) for(var service:part.path("services")) {
                if(!(service.path("ports") instanceof ArrayNode ports)) continue;
                for(int i=0;i<ports.size();i++) {
                    var console=CONSOLE.matcher(ports.get(i).asText());
                    if(!console.matches()) continue;
                    var port=consoles.apply(base+"-"+console.group(1));
                    if(port!=null) ports.set(i,TextNode.valueOf("127.0.0.1:"+port+":"+console.group(1)));
                }
            }
            services.setAll((ObjectNode)part.get("services"));
            volumes.setAll((ObjectNode)part.get("volumes"));
        }
        // The volume may outlive its container after "down" or "drop and keep data".
        volumes.forEach(volume -> ((ObjectNode)volume).withObject("/labels").put("io.portkit.managed","true"));
        connectMonitoring(config,scrape);
        return config;
    }

    static final Pattern SCRAPE=Pattern.compile("(?:127\\.0\\.0\\.1|host\\.docker\\.internal):([1-9][0-9]{0,4})");

    private static void connectMonitoring(ObjectNode config,String scrape) {
        if(!(config.at("/services/prometheus") instanceof ObjectNode prometheus)) return;
        if(scrape!=null && !scrape.isEmpty()) {
            var target=SCRAPE.matcher(scrape);
            if(!target.matches() || Integer.parseInt(target.group(1))>65535)
                throw new IllegalArgumentException("Monitoring scrape target must be 127.0.0.1:<port> or host.docker.internal:<port>.");
            // Inside the container 127.0.0.1 is Prometheus itself, so reach the application through the host.
            String text="global:\n  scrape_interval: 15s\nscrape_configs:\n"
                +"  - job_name: prometheus\n    static_configs:\n      - targets: ['127.0.0.1:9090']\n"
                +"  - job_name: portkit-host\n    metrics_path: /actuator/prometheus\n"
                +"    static_configs:\n      - targets: ['host.docker.internal:"+target.group(1)+"']\n";
            prometheus.putArray("extra_hosts").add("host.docker.internal:host-gateway");
            config.withObject("/configs").putObject("portkit-prometheus").put("content",text);
            prometheus.putArray("configs").addObject().put("source","portkit-prometheus")
                .put("target","/etc/prometheus/prometheus.yml");
        }
        if(config.at("/services/grafana") instanceof ObjectNode grafana) {
            config.withObject("/configs").putObject("portkit-datasource").put("content","apiVersion: 1\ndatasources:\n"
                +"  - name: PortKit Prometheus\n    type: prometheus\n    url: http://prometheus:9090\n"
                +"    access: proxy\n    isDefault: true\n");
            grafana.putArray("configs").addObject().put("source","portkit-datasource")
                .put("target","/etc/grafana/provisioning/datasources/portkit.yml");
        }
    }

    /** A Compose file that only needs public images, for CI and teammates without PortKit. */
    static String export(List<ServerRequest> requests,ObjectMapper json,CustomImage custom,String scrape) {
        var config=render(requests,json,custom,scrape,null);
        if(config.at("/services/redis") instanceof ObjectNode redis) {
            redis.put("image","redis:7-alpine");
            redis.remove(List.of("environment","init"));
            ((ArrayNode)redis.get("ports")).remove(1);
            redis.putArray("volumes").add("redis:/data");
            redis.putObject("healthcheck").put("interval","3s").put("timeout","5s").put("retries",20)
                .putArray("test").add("CMD").add("redis-cli").add("ping");
        }
        if(config.at("/services/kafka") instanceof ObjectNode kafka) {
            kafka.put("image","apache/kafka:3.9.1");
            kafka.remove("init");
            ((ObjectNode)kafka.get("environment")).remove("PORTKIT_BROKER_PORT");
            ((ArrayNode)kafka.get("ports")).remove(1);
            ((ObjectNode)kafka.get("healthcheck")).putArray("test").add("CMD-SHELL")
                .add("/opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka:29092 --list");
        }
        // Without PortKit's labels the file never appears as, or shares volumes with, a managed server.
        config.get("services").forEach(service->((ObjectNode)service).remove("labels"));
        config.get("volumes").forEach(volume->((ObjectNode)volume).remove("labels"));
        var options=new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setSplitLines(false);
        String note=config.path("services").has("sqlserver")
            ? "# Review https://aka.ms/useterms, then add ACCEPT_EULA: \"Y\" to the sqlserver environment.\n" : "";
        return "# Exported by PortKit. Run: docker compose -f compose.portkit.yml up -d --wait\n"
            +"# Local development passwords only. Data starts empty and stays separate from PortKit.\n"+note
            +new Yaml(options).dump(json.convertValue(config,LinkedHashMap.class)).stripTrailing();
    }

    static ObjectNode kit(List<ServerRequest> requests) {
        String framework=requests.getFirst().framework();
        if(framework.equals("spring-boot-yml")) return yaml(requests);
        if(Kits.FILES.containsKey(framework)) return Kits.kit(framework,requests,Templates::environment);
        var first=kit(requests.getFirst());
        if(requests.size()==1) return first;
        String joined=requests.stream().map(Templates::kit).map(k->k.get("text").asText())
            .collect(Collectors.joining("\n\n"));
        return first.put("text",joined);
    }

    static ObjectNode kit(ServerRequest request) {
        ServiceCatalog.spec(request);
        if(request.framework().equals("spring-boot-yml")) return yaml(List.of(request));
        String framework=request.framework();
        if(Kits.FILES.containsKey(framework)) return Kits.kit(framework,List.of(request),Templates::environment);
        String text=text(request,framework);
        if(framework.equals("env")) text="# "+request.service()+"\n"+text;
        return JsonNodeFactory.instance.objectNode().put("file",FILES.get(framework)).put("text",text);
    }

    private static String environment(ServerRequest request) { return text(request,"env"); }

    private static String text(ServerRequest request,String framework) {
        String base=ServiceCatalog.base(request.service()),address="127.0.0.1:"+request.port();
        if(base.equals("custom")) return switch(framework) {
            case "spring-boot" -> "# Custom image\nportkit.custom.address="+address;
            case "django" -> "CUSTOM_ADDRESS = \""+address+"\"";
            case "express" -> "export const customAddress = '"+address+"'";
            default -> "CUSTOM_ADDRESS="+address;
        };
        return render(base.equals("pgvector")?"postgres":base,framework+".txt",request.port());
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
