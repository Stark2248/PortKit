package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import local.portkit.integration.DockerClient;
import local.portkit.model.ServerRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import java.net.*;
import java.nio.file.Path;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class KafkaUiServiceTest {
    private final ObjectMapper json=new ObjectMapper();

    @Test void onlyHealthyManagedKafkaCanLaunch() {
        var docker=mock(DockerClient.class);
        var servers=mock(ServerService.class);
        var service=new KafkaUiService(servers,docker);
        String id="a".repeat(64);
        var row=json.createObjectNode().put("service","postgres").put("state","running").put("health","healthy");
        when(servers.list()).thenReturn(Map.of(id,row));
        assertThrows(IllegalArgumentException.class,()->service.start("bad"));
        assertThrows(IllegalArgumentException.class,()->service.start(id));
        assertThrows(IllegalArgumentException.class,()->service.start("b".repeat(64)));
        row.put("service","kafka").put("health","starting");
        assertThrows(IllegalStateException.class,()->service.start(id));
        verifyNoInteractions(docker);
    }

    @Test @EnabledIfSystemProperty(named="kafka.ui.test",matches="true")
    void connectsAndCleansUp(@TempDir Path folder) throws Exception {
        var docker=new DockerClient();
        var servers=new ServerService(json,docker);
        var service=new KafkaUiService(servers,docker);
        int port;
        try(var socket=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))) { port=socket.getLocalPort(); }
        var config=(ObjectNode)json.readTree(Templates.compose(new ServerRequest("kafka",port,"env")));
        ((ObjectNode)config.at("/services/kafka")).remove("volumes");
        config.remove("volumes");
        Path dir=folder.toRealPath();
        String id=null;
        try {
            docker.compose(dir,config.toString(),"up");
            id=servers.list().values().stream().filter(r->dir.toString().equals(r.path("dir").asText()))
                .findFirst().orElseThrow().get("id").asText();
            assertTrue(servers.list().get(id).path("kafkaUiBundled").asBoolean());
            var status=service.status(id);
            for(int i=0;i<60 && status.state().equals("starting");i++) {
                Thread.sleep(1000);
                status=service.status(id);
            }
            assertEquals("ready",status.state());
            assertEquals(status,service.start(id));
            var conn=URI.create(status.url()+"api/clusters").toURL().openConnection(Proxy.NO_PROXY);
            conn.setReadTimeout(20000);
            try(var data=conn.getInputStream()) {
                var cluster=json.readTree(data).path(0);
                assertEquals("PortKit-"+port,cluster.path("name").asText());
                assertEquals("online",cluster.path("status").asText().toLowerCase());
                assertTrue(cluster.path("readOnly").isBoolean());
                assertFalse(cluster.path("readOnly").asBoolean());
            }
            String api=status.url()+"api/clusters/PortKit-"+port+"/topics";
            post(api,Map.of("name","portkit-check","partitions",1,"replicationFactor",1,"configs",Map.of()));
            post(api+"/portkit-check/messages",Map.of("partition",0,"key","check","value","portkit-write-ok",
                "keySerde","String","valueSerde","String","headers",Map.of()));
            var message=docker.call("exec",id,"/opt/kafka/bin/kafka-console-consumer.sh","--bootstrap-server","kafka:29092",
                "--topic","portkit-check","--from-beginning","--max-messages","1","--timeout-ms","10000");
            assertEquals("portkit-write-ok",message);
            servers.action(id,"stop");
            assertEquals("stopped",service.status(id).state());
        } finally {
            docker.compose(dir,config.toString(),"down");
        }
    }

    private void post(String url,Object payload) throws Exception {
        var conn=(HttpURLConnection)URI.create(url).toURL().openConnection(Proxy.NO_PROXY);
        conn.setReadTimeout(30000);
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type","application/json");
        conn.setDoOutput(true);
        try(var out=conn.getOutputStream()) { json.writeValue(out,payload); }
        int code=conn.getResponseCode();
        if(code<200 || code>=300) fail(url+" returned "+code+" "+new String(conn.getErrorStream().readNBytes(500)));
        conn.disconnect();
    }
}
