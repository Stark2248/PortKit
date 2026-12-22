package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.integration.DockerClient;
import local.portkit.model.ServerRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import java.net.*;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="port.docker.test",matches="true")
class PortAllocationIntegrationTest {
    @Test void rechecksPreviewAndUsesActualPortEverywhere() throws Exception {
        var json=new ObjectMapper();
        var docker=new DockerClient();
        var servers=new ServerService(json,docker);
        var provisioner=new ProvisioningService(servers,docker,json);
        var input=json.readValue("{\"service\":\"redis\",\"framework\":\"spring-boot-yml\"}",ServerRequest.class);
        int preview=provisioner.kit(input).path("port").asInt();
        try(var taken=new ServerSocket(preview,1,InetAddress.getByName("127.0.0.1"))) {
            var kit=provisioner.create(input);
            int actual=kit.path("port").asInt();
            Path dir=Path.of("projects","redis-"+actual).toRealPath();
            var row=servers.list().values().stream().filter(r->dir.toString().equals(r.path("dir").asText()))
                .findFirst().orElseThrow();
            String volume=servers.verifiedVolume(row);
            try {
                assertTrue(actual>preview);
                assertEquals(actual,row.path("port").asInt());
                var yaml=new org.springframework.beans.factory.config.YamlPropertiesFactoryBean();
                yaml.setResources(new org.springframework.core.io.ByteArrayResource(
                    kit.path("text").asText().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                assertEquals(Integer.toString(actual),yaml.getObject().getProperty("spring.data.redis.port"));
                assertEquals("redis:"+actual,json.readTree(Files.readString(dir.resolve("portkit.json"))).get(0).asText());
                assertThrows(IllegalStateException.class,()->provisioner.create(new ServerRequest("redis",preview,"env")));
                servers.action(row.path("id").asText(),"stop");
                assertNotEquals(actual,provisioner.kit(input).path("port").asInt());
            } finally {
                docker.compose(dir,Templates.compose(new ServerRequest("redis",actual,"env")),"down");
                docker.call("volume","rm",volume);
            }
        }
    }
}
