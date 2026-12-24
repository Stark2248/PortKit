package local.portkit.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import local.portkit.model.CustomImageRequest;
import java.util.*;
import java.util.regex.Pattern;

record CustomImage(String reference,int containerPort,Map<String,String> environment,
                   String volumeName,String volumePath,List<String> command) {
    private static final Pattern TAG=Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}");
    private static final Pattern KEY=Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,63}");
    private static final Pattern VOLUME=Pattern.compile("[a-z][a-z0-9_-]{0,39}");
    private static final Pattern PATH=Pattern.compile("/[A-Za-z0-9._/-]{1,255}");

    static CustomImage validate(CustomImageRequest input) {
        if(!input.confirmed()) throw new IllegalArgumentException("Confirm the selected image before starting it.");
        String repo=input.repository();
        if(repo==null || repo.length()>255 || !ImageSearchService.REPOSITORY.matcher(repo).matches()
            || repo.startsWith("portkit-local/"))
            throw new IllegalArgumentException("Select a valid Docker Hub repository.");
        if(input.tag()==null || !TAG.matcher(input.tag()).matches())
            throw new IllegalArgumentException("Enter a valid image tag such as latest or alpine.");
        if(!validPort(input.containerPort()) || input.port()!=null && !validPort(input.port()))
            throw new IllegalArgumentException("Ports must be between 1 and 65535.");
        var env=validateEnvironment(input.environment());
        boolean hasName=input.volumeName()!=null && !input.volumeName().isBlank();
        boolean hasPath=input.volumePath()!=null && !input.volumePath().isBlank();
        if(hasName!=hasPath) throw new IllegalArgumentException("A named volume needs both a name and a container path.");
        String volumeName=hasName?input.volumeName().trim():"";
        String volumePath=hasPath?input.volumePath().trim():"";
        if(hasName && (!VOLUME.matcher(volumeName).matches() || !PATH.matcher(volumePath).matches()
            || volumePath.contains("..") || volumePath.contains("//") || volumePath.endsWith("/")))
            throw new IllegalArgumentException("Use a named volume and an absolute container path without '..'.");
        if(ServiceCatalog.isDataVolume(volumeName))
            throw new IllegalArgumentException("Choose a volume name that is not a PortKit service name.");
        var command=validateCommand(input.command());
        return new CustomImage(repo+":"+input.tag(),input.containerPort(),env,volumeName,volumePath,command);
    }

    private static Map<String,String> validateEnvironment(Map<String,String> input) {
        if(input==null || input.isEmpty()) return Map.of();
        if(input.size()>50) throw new IllegalArgumentException("Use at most 50 environment variables.");
        var result=new LinkedHashMap<String,String>();
        for(var entry:input.entrySet()) {
            String key=entry.getKey(),value=entry.getValue();
            if(key==null || !KEY.matcher(key).matches() || value==null || value.length()>4096
                || value.indexOf('\0')>=0 || value.indexOf('\n')>=0 || value.indexOf('\r')>=0)
                throw new IllegalArgumentException("Invalid environment variable name or value.");
            result.put(key,value);
        }
        return Collections.unmodifiableMap(result);
    }

    private static List<String> validateCommand(List<String> input) {
        if(input==null || input.isEmpty()) return List.of();
        if(input.size()>20) throw new IllegalArgumentException("Use at most 20 command arguments.");
        for(String part:input)
            if(part==null || part.length()>256 || part.indexOf('\0')>=0)
                throw new IllegalArgumentException("Invalid command argument.");
        return List.copyOf(input);
    }

    private static boolean validPort(int port) { return port>0 && port<=65535; }

    String compose(int host) {
        var config=JsonNodeFactory.instance.objectNode();
        addTo(config.putObject("services"),config.putObject("volumes"),host);
        if(volumeName.isEmpty()) config.remove("volumes");
        config.putObject("networks").putObject("default").putObject("labels").put("io.portkit.custom","true");
        return config.toString();
    }

    // Compose would otherwise replace $NAME inside passwords and arguments.
    private static String literal(String value) { return value.replace("$","$$"); }

    /** Adds this image to a project that can also contain managed services. */
    void addTo(ObjectNode services,ObjectNode volumes,int host) {
        var service=services.putObject("custom").put("image",reference);
        var labels=service.putObject("labels").put("io.portkit.managed","true")
            .put("io.portkit.container-port",Integer.toString(containerPort));
        service.putArray("ports").add("127.0.0.1:"+host+":"+containerPort+"/tcp");
        service.putArray("security_opt").add("no-new-privileges:true");
        if(!environment.isEmpty()) {
            var env=service.putObject("environment");
            environment.forEach((key,value)->env.put(key,literal(value)));
        }
        if(!volumeName.isEmpty()) {
            labels.put("io.portkit.volume",volumeName).put("io.portkit.custom-volume","true");
            service.putArray("volumes").add(volumeName+":"+volumePath);
            volumes.putObject(volumeName).putObject("labels")
                .put("io.portkit.managed","true").put("io.portkit.custom-volume","true");
        }
        if(!command.isEmpty()) {
            var args=service.putArray("command");
            command.forEach(value->args.add(literal(value)));
        }
    }

    static int identify(JsonNode container,JsonNode labels) {
        if(!"true".equals(labels.path("io.portkit.managed").asText())) return 0;
        int port=labels.path("io.portkit.container-port").asInt();
        String ref=container.at("/Config/Image").asText();
        int colon=ref.lastIndexOf(':');
        if(colon<1 || colon>255 || !ImageSearchService.REPOSITORY.matcher(ref.substring(0,colon)).matches()
            || !TAG.matcher(ref.substring(colon+1)).matches() || !validPort(port)) return 0;
        var ports=container.at("/HostConfig/PortBindings");
        var binding=ports.path(port+"/tcp");
        if(ports.size()!=1 || binding.size()!=1 || !validPort(binding.path(0).path("HostPort").asInt())) return 0;
        return port;
    }

    static String volume(JsonNode labels) {
        if(!"true".equals(labels.path("io.portkit.custom-volume").asText())) return "";
        String name=labels.path("io.portkit.volume").asText();
        return VOLUME.matcher(name).matches()?name:"";
    }
}
