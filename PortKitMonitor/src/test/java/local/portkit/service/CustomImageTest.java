package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.integration.*;
import local.portkit.model.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.net.*;
import java.net.http.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class CustomImageTest {
    private final ObjectMapper json=new ObjectMapper();

    @Test void acceptsOnlyExplicitDockerHubTcpRequests() throws Exception {
        for(String repo:List.of("localhost/name","quay.io/test","--help","a/b/c","nginx:1","portkit-local/kafka-kafbat"))
            assertThrows(IllegalArgumentException.class,()->CustomImage.validate(new CustomImageRequest(repo,"latest",80,null,true)));
        for(var request:List.of(new CustomImageRequest("nginx","latest",80,null,false),
            new CustomImageRequest("nginx","latest",0,null,true),new CustomImageRequest("nginx","alpine",80,65536,true),
            new CustomImageRequest("nginx","${INJECT}",80,null,true)))
            assertThrows(IllegalArgumentException.class,()->CustomImage.validate(request));
        var image=CustomImage.validate(new CustomImageRequest("nginx","alpine",80,8181,true));
        var service=json.readTree(image.compose(8181)).at("/services/custom");
        assertEquals("nginx:alpine",service.path("image").asText());
        assertEquals("127.0.0.1:8181:80/tcp",service.at("/ports/0").asText());
        for(String key:List.of("privileged","command","volumes","environment")) assertFalse(service.has(key));
        var allocator=new PortAllocator(List.of(json.createObjectNode().put("port",8181)),null);
        assertThrows(IllegalStateException.class,()->allocator.custom(8181,80));
    }

    @Test @EnabledIfSystemProperty(named="custom.docker.test",matches="true")
    void nginxLifecycle() throws Exception {
        var docker=new DockerClient();
        var servers=new ServerService(json,docker);
        var service=new ProvisioningService(servers,docker,json);
        String tag=System.getProperty("custom.nginx.tag","alpine");
        Integer selected=null;
        if(tag.equals("latest")) {
            try(var socket=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))) { selected=socket.getLocalPort(); }
        }
        var row=service.custom(new CustomImageRequest("nginx",tag,80,selected,true),UUID.randomUUID());
        String id=row.path("id").asText(),port=row.path("port").asText();
        try {
            assertEquals("nginx:"+tag,row.path("image").asText());
            if(selected!=null) assertEquals(selected.toString(),port);
            assertEquals(80,row.path("containerPort").asInt());
            assertThrows(IllegalStateException.class,()->service.custom(
                new CustomImageRequest("nginx","alpine",80,Integer.valueOf(port),true),null));
            assertThrows(IllegalArgumentException.class,()->servers.drop(id,new DropRequest(true,port,true,port)));
            servers.action(id,"restart");
            try(var client=HttpClient.newHttpClient()) {
                var get=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/")).timeout(java.time.Duration.ofSeconds(5)).build();
                for(int n=0;n<12;n++) {
                    try {
                        assertTrue(client.send(get,HttpResponse.BodyHandlers.ofString()).body().contains("Welcome to nginx"));
                        break;
                    } catch(java.io.IOException ex) { if(n==11) throw ex; Thread.sleep(500); }
                }
            }
            servers.action(id,"stop");
            var lines=new ArrayList<String>();
            new ContainerLogService(servers,new DockerLogs()).stream(id,batch->lines.addAll(batch.lines()));
            assertTrue(lines.stream().anyMatch(line->line.contains("GET /")));
            servers.action(id,"start");
            assertEquals("running",new ServerService(json,docker).list().get(id).path("state").asText());
        } finally {
            servers.drop(id,new DropRequest(true,port,false,""));
        }
        assertFalse(servers.list().containsKey(id));
    }
}
