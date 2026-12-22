package local.portkit.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import local.portkit.integration.DockerClient;
import java.util.*;

final class ServerConsoles {
    private record Console(String name,int port,String path,boolean companion) {}
    private static final Map<String,Console> CONSOLES=Map.of(
        "mongodb",new Console("Mongo Express",8081,"/",true),
        "mysql",new Console("phpMyAdmin",80,"/",true),
        "elasticsearch",new Console("Kibana",5601,"/",true),
        "rabbitmq",new Console("RabbitMQ Management",15672,"/",false),
        "minio",new Console("MinIO Console",9001,"/",false),
        "keycloak",new Console("Keycloak Admin",8080,"/admin/",false),
        "mailpit",new Console("Mailpit inbox",8025,"/",false),
        "localstack",new Console("LocalStack health",4566,"/_localstack/health",false),
        "prometheus",new Console("Prometheus",9090,"/",false),
        "grafana",new Console("Grafana",3000,"/",false));

    // Companion services share their parent's Compose identity, but have no dashboard row or data volume.
    static void attach(ObjectNode row,JsonNode containers) {
        String service=row.path("service").asText();
        var console=CONSOLES.get(service);
        if(console==null) return;
        row.put("consoleName",console.name());
        String dir=row.path("dir").asText();
        for(var container:containers) {
            String id=container.path("Id").asText();
            if(console.companion()) {
                var labels=container.path("Config").path("Labels");
                if(!service.equals(labels.path("io.portkit.console").asText())
                    || !id.matches("[0-9a-f]{64}")
                    || !(service+"-ui").equals(labels.path("com.docker.compose.service").asText())
                    || !"False".equals(labels.path("com.docker.compose.oneoff").asText())
                    || !dir.equals(labels.path("com.docker.compose.project.working_dir").asText())
                    || !DockerClient.project(dir).equals(labels.path("com.docker.compose.project").asText())
                    || !"127.0.0.1".equals(container.path("HostConfig").path("PortBindings")
                        .path(console.port()+"/tcp").path(0).path("HostIp").asText())) continue;
                row.put("companionId",id).put("companionRunning",container.at("/State/Running").asBoolean());
            } else if(!id.equals(row.path("id").asText())) continue;
            var binding=container.path("NetworkSettings").path("Ports").path(console.port()+"/tcp").path(0);
            int port=binding.path("HostPort").asInt();
            if(port>0 && port<=65535 && "127.0.0.1".equals(binding.path("HostIp").asText())
                && "running".equals(row.path("state").asText()) && container.at("/State/Running").asBoolean())
                row.put("consoleUrl","http://127.0.0.1:"+port+console.path());
            return;
        }
    }

    static void stop(DockerClient docker,ObjectNode row) {
        KafkaUiService.stopFor(docker,row);
        if(row.path("companionRunning").asBoolean()) docker.call("stop",row.get("companionId").asText());
    }

    static void start(DockerClient docker,ObjectNode row) {
        if(row.has("companionId")) docker.call("start",row.get("companionId").asText());
    }
}
