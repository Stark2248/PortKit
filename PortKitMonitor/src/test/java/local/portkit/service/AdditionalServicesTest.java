package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import local.portkit.integration.DockerClient;
import local.portkit.model.ServerRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdditionalServicesTest {
    private final ObjectMapper json=new ObjectMapper();

    @Test void sqlServerRequiresConsentAndSupportedEngine() throws Exception {
        var docker=mock(DockerClient.class);
        var servers=mock(ServerService.class);
        when(servers.refresh()).thenReturn(json.createArrayNode());
        var service=new ProvisioningService(servers,docker,json);
        var request=new ServerRequest("sqlserver",1433,"env");
        assertFalse(Templates.compose(List.of(request),json).contains("ACCEPT_EULA"));
        assertTrue(assertThrows(IllegalArgumentException.class,()->service.create(request)).getMessage().contains("license"));
        verifyNoInteractions(docker);
        var accepted=new ServerRequest("sqlserver",1433,"env",true);
        when(docker.call("version","--format","{{.Server.Os}}/{{.Server.Arch}}")).thenReturn("linux/arm64");
        assertTrue(assertThrows(IllegalStateException.class,()->service.create(accepted)).getMessage().contains("x86-64"));
        assertEquals("Y",json.readTree(Templates.compose(List.of(accepted),json))
            .at("/services/sqlserver/environment/ACCEPT_EULA").asText());
    }

    @Test void ignoresOtherProjectsAndPublicBindings() throws Exception {
        var row=json.createObjectNode().put("service","mysql").put("dir","test").put("state","running");
        var containers=json.createArrayNode();
        var ui=containers.addObject().put("Id","a".repeat(64));
        var labels=ui.putObject("Config").putObject("Labels").put("io.portkit.console","mysql")
            .put("com.docker.compose.service","mysql-ui").put("com.docker.compose.oneoff","False")
            .put("com.docker.compose.project.working_dir","test").put("com.docker.compose.project","other");
        ui.putObject("State").put("Running",true);
        var binding=ui.putObject("HostConfig").putObject("PortBindings").putArray("80/tcp").addObject().put("HostIp","127.0.0.1");
        ui.putObject("NetworkSettings").putObject("Ports").putArray("80/tcp").addObject().put("HostIp","127.0.0.1").put("HostPort","12345");
        ServerConsoles.attach(row,containers);
        assertFalse(row.has("companionId"));
        labels.put("com.docker.compose.project",DockerClient.project("test"));
        binding.put("HostIp","0.0.0.0");
        ServerConsoles.attach(row,containers);
        assertFalse(row.has("companionId"));
        binding.put("HostIp","127.0.0.1");
        ServerConsoles.attach(row,containers);
        assertEquals("http://127.0.0.1:12345/",row.path("consoleUrl").asText());
    }

    @Test @EnabledIfSystemProperty(named="services.docker.test",matches="true")
    void managedConsoles() throws Exception {
        var docker=new DockerClient();
        var servers=new ServerService(json,docker);
        for(String name:List.of("localstack","mongodb")) {
            var dir=Files.createTempDirectory(Path.of("."),"check-").toRealPath();
            int port;
            try(var socket=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))) { port=socket.getLocalPort(); }
            var config=(ObjectNode)json.readTree(Templates.compose(new ServerRequest(name,port,"env")));
            config.remove("volumes");
            var primary=(ObjectNode)config.at("/services/"+name);
            primary.remove("volumes");
            primary.withArray("tmpfs").add((name.equals("mongodb")?"/data/db":"/var/lib/localstack")+":mode=1777,size=1g");
            try {
                docker.compose(dir,config.toString(),"up");
                var rows=servers.list().values().stream().filter(r->dir.toString().equals(r.path("dir").asText())).toList();
                assertEquals(1,rows.size());
                var row=rows.getFirst();
                String id=row.path("id").asText();
                assertTrue(row.has("consoleUrl"),row.toString());
                if(name.equals("localstack")) {
                    docker.call("exec",id,"awslocal","s3api","create-bucket","--bucket","portkit-check");
                    var resources=new LocalStackService(docker,servers,json).resources(id);
                    assertEquals(4,resources.size());
                    assertTrue(resources.get("S3 buckets").contains("portkit-check"));
                } else {
                    assertTrue(row.path("companionRunning").asBoolean());
                    servers.action(id,"restart");
                    var url=URI.create(servers.list().get(id).path("consoleUrl").asText());
                    var request=HttpRequest.newBuilder(url).timeout(java.time.Duration.ofSeconds(5))
                        .header("Authorization","Basic "+java.util.Base64.getEncoder().encodeToString("app:LocalDev42".getBytes())).build();
                    try(var client=HttpClient.newHttpClient()) {
                        for(int n=0;n<30;n++) {
                            Thread.sleep(1000);
                            try { if(client.send(request,HttpResponse.BodyHandlers.discarding()).statusCode()==200) break; }
                            catch(java.io.IOException ignored) {}
                            if(n==29) fail("Mongo Express did not recover after restart");
                        }
                    }
                    servers.action(id,"stop");
                    assertFalse(servers.list().get(id).path("companionRunning").asBoolean());
                }
            } finally {
                docker.compose(dir,config.toString(),"down");
            }
        }
    }
}
