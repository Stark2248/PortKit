package local.portkit.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import local.portkit.model.CustomImageRequest;
import java.util.regex.Pattern;

record CustomImage(String reference,int containerPort) {
    private static final Pattern TAG=Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}");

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
        return new CustomImage(repo+":"+input.tag(),input.containerPort());
    }

    private static boolean validPort(int port) { return port>0 && port<=65535; }

    String compose(int host) {
        var config=JsonNodeFactory.instance.objectNode();
        var service=config.putObject("services").putObject("custom").put("image",reference);
        service.putObject("labels").put("io.portkit.managed","true")
            .put("io.portkit.container-port",Integer.toString(containerPort));
        service.putArray("ports").add("127.0.0.1:"+host+":"+containerPort+"/tcp");
        service.putArray("security_opt").add("no-new-privileges:true");
        config.putObject("networks").putObject("default").putObject("labels").put("io.portkit.custom","true");
        return config.toString();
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
}
