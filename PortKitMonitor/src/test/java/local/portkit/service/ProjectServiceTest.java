package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ProjectServiceTest {
    final ObjectMapper json=new ObjectMapper();

    @Test void cliAutoAllocationRespectsExplicitPortsAndPersistsTheChoice() throws Exception {
        var engine=org.mockito.Mockito.mock(ServerService.class);
        var inventory=json.createArrayNode();
        inventory.addObject().put("port","6380").put("state","exited");
        org.mockito.Mockito.when(engine.refresh()).thenReturn(inventory);
        var projects=new ProjectService(null,null,engine,json);
        var inputs=List.of("redis","kafka:6379");
        var manifest=projects.manifest(inputs,null);
        var saved=ProjectService.parse(json.readTree(manifest),"env");
        assertTrue(saved.getFirst().port()>=6381);
        assertEquals(6379,saved.getLast().port());
        assertEquals(manifest,projects.manifest(inputs,manifest));
        assertThrows(IllegalArgumentException.class,()->projects.manifest(List.of("redis:6379","kafka"),manifest));
    }

    @Test void existingBareProjectKeepsItsOwnPort(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        var inventory=json.createArrayNode();
        inventory.addObject().put("port","16888").put("dir",dir.toString()).put("service","redis");
        var requests=ProjectService.parse(json.readTree("[\"redis\"]"),"env");
        var selected=new PortAllocator(inventory,dir).project(requests);
        assertEquals(16888,selected.getFirst().port());
    }

    @Test void projectValidation() throws Exception {
        for(String manifest:List.of("[]","{}","[null]","[\"unknown\"]","[\"postgres:0\"]",
            "[\"redis:65536\"]","[\"redis:abc\"]","[\"redis\",\"redis:6380\"]",
            "[\"postgres\",\"pgvector:5433\"]","[\"postgres:9092\",\"kafka:9092\"]")) {
            var input=json.readTree(manifest);
            assertThrows(IllegalArgumentException.class,()->ProjectService.parse(input,"env"));
        }
    }

    @Test void combinedTemplatesUseSameSingleServiceDefinitions() throws Exception {
        var input=json.readTree("[\"postgres:5432\",\"kafka:19092\",\"redis:6380\"]");
        for(String framework:ServiceCatalog.FRAMEWORKS.keySet()) {
            var requests=ProjectService.parse(input,framework);
            var config=json.readTree(Templates.compose(requests,json));
            assertEquals(3,config.path("services").size());
            assertEquals(3,config.path("volumes").size());
            assertEquals("HOST://127.0.0.1:19092,INTERNAL://kafka:29092",
                config.at("/services/kafka/environment/KAFKA_ADVERTISED_LISTENERS").asText());
            var kit=Templates.kit(requests);
            if(framework.equals("spring-boot-yml")) {
                assertEquals("application-portkit.yml",kit.get("file").asText());
                var yaml=new org.springframework.beans.factory.config.YamlPropertiesFactoryBean();
                yaml.setResources(new org.springframework.core.io.ByteArrayResource(kit.get("text").asText().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                var settings=yaml.getObject();
                assertEquals("jdbc:postgresql://127.0.0.1:5432/app",settings.getProperty("spring.datasource.url"));
                assertEquals("6380",settings.getProperty("spring.data.redis.port"));
                assertEquals("127.0.0.1:19092",settings.getProperty("spring.kafka.bootstrap-servers"));
                assertEquals("PLAINTEXT",settings.getProperty("spring.kafka.properties.security.protocol"));
                continue;
            }
            if(Kits.FILES.containsKey(framework)) {
                // These formats need one valid file, so their settings are merged instead of joined.
                for(var request:requests) assertTrue(kit.get("text").asText().contains(":"+request.port()),framework);
                if(framework.equals("dotnet")) assertEquals("127.0.0.1:6380",
                    json.readTree(kit.get("text").asText()).at("/ConnectionStrings/redis").asText());
                continue;
            }
            for(var request:requests) {
                assertTrue(kit.get("text").asText().contains(Templates.kit(request).get("text").asText()));
                assertEquals(Templates.kit(request),Templates.kit(List.of(request)));
            }
        }
    }
}
