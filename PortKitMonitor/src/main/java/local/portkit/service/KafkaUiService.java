package local.portkit.service;

import com.fasterxml.jackson.databind.node.ObjectNode;
import local.portkit.integration.DockerClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.net.*;
import java.util.regex.Pattern;

@Service
public class KafkaUiService {
    static final String IMAGE=DockerClient.KAFKA_UI_IMAGE;
    private static final String LABEL="io.portkit.kafka-ui=";
    private static final Pattern BINDING=Pattern.compile("127\\.0\\.0\\.1:([0-9]{1,5})");
    private final ServerService servers;
    private final DockerClient docker;

    private final ConsolePorts ports;

    @Autowired KafkaUiService(ServerService servers,DockerClient docker,ConsolePorts ports) {
        this.servers=servers;
        this.docker=docker;
        this.ports=ports;
    }
    KafkaUiService(ServerService servers,DockerClient docker) {
        this(servers,docker,new ConsolePorts(new com.fasterxml.jackson.databind.ObjectMapper(),null));
    }

    public record Status(String state,String url) {}
    private static final Status OFF=new Status("stopped","");
    private static String name(String id) { return "portkit-kafka-ui-"+id.substring(0,16); }

    private ObjectNode broker(String id) {
        if(!id.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Invalid Kafka broker.");
        var row=servers.list().get(id);
        if(row==null || !"kafka".equals(row.path("service").asText()))
            throw new IllegalArgumentException("Select a PortKit Kafka broker and refresh.");
        return row;
    }

    static String find(DockerClient docker,String id) {
        String result=docker.call("ps","--no-trunc","-q","--filter","name=^/"+name(id)+"$",
            "--filter","label="+LABEL+id);
        if(!result.isEmpty() && !result.matches("[a-f0-9]{64}"))
            throw new IllegalStateException("Cannot verify the Kafka UI container.");
        return result;
    }

    static void stopFor(DockerClient docker,ObjectNode row) {
        if(!"kafka".equals(row.path("service").asText()) || row.path("kafkaUiBundled").asBoolean()) return;
        String container=find(docker,row.get("id").asText());
        if(!container.isEmpty()) docker.call("stop",container);
    }

    public Status stop(String id) {
        synchronized(servers) {
            var row=broker(id);
            if(row.path("kafkaUiBundled").asBoolean())
                throw new IllegalStateException("Kafka and its UI share one container. Stop Kafka to stop both.");
            stopFor(docker,row);
        }
        return OFF;
    }

    public Status status(String id) {
        var row=broker(id);
        if(row.path("kafkaUiBundled").asBoolean())
            return "running".equals(row.path("state").asText()) ? probe(id) : OFF;
        String container=find(docker,id);
        if(container.isEmpty()) return OFF;
        String mode=docker.call("inspect","--format","{{index .Config.Labels \"io.portkit.kafka-ui-mode\"}}",container);
        if(!"write".equals(mode)) return new Status("legacy","");
        return probe(container);
    }

    public synchronized Status start(String id) {
        var current=broker(id);
        requireHealthy(current);
        if(current.path("kafkaUiBundled").asBoolean()) return probe(id);
        if(find(docker,id).isEmpty()) docker.ensureKafkaUiImage();
        String container;
        synchronized(servers) {
            var row=broker(id);
            requireHealthy(row);
            container=find(docker,id);
            if(container.isEmpty()) {
                String network=DockerClient.project(row.get("dir").asText())+"_default";
                String dir=row.get("dir").asText();
                ports.release(dir);
                String publish="127.0.0.1:"+ports.port(dir,"kafka-8080")+":8080";
                container=docker.call("run","--detach","--rm","--pull","never","--name",name(id),
                    "--label",LABEL+id,"--label","io.portkit.kafka-ui-mode=write",
                    "--network",network,"--publish",publish,
                    "--env","KAFKA_CLUSTERS_0_NAME=PortKit-"+row.get("port").asText(),
                    "--env","KAFKA_CLUSTERS_0_BOOTSTRAPSERVERS=kafka:29092",
                    "--env","KAFKA_CLUSTERS_0_READONLY=false","--env","DYNAMIC_CONFIG_ENABLED=false",IMAGE);
                if(!container.matches("[a-f0-9]{64}")) throw new IllegalStateException("Kafka UI failed to start.");
            }
        }
        return probe(container);
    }

    private static void requireHealthy(ObjectNode row) {
        if(!"running".equals(row.path("state").asText()) || !"healthy".equals(row.path("health").asText()))
            throw new IllegalStateException("Start Kafka and wait for the broker to become healthy.");
    }

    private Status probe(String container) {
        var binding=BINDING.matcher(docker.call("port",container,"8080/tcp"));
        if(!binding.matches() || Integer.parseInt(binding.group(1))>65535)
            throw new IllegalStateException("Kafka UI needs a local Docker port. Stop the UI and try again.");
        String url="http://"+binding.group()+"/";
        try {
            var connection=(HttpURLConnection)URI.create(url+"actuator/health").toURL().openConnection(Proxy.NO_PROXY);
            connection.setConnectTimeout(500);
            connection.setReadTimeout(1000);
            connection.setInstanceFollowRedirects(false);
            try {
                if(connection.getResponseCode()==200) return new Status("ready",url);
            } finally { connection.disconnect(); }
        } catch(IOException ignored) { /* Kafbat is still starting. */ }
        return new Status("starting","");
    }
}
