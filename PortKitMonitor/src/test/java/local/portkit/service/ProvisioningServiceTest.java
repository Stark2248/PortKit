package local.portkit.service;

import local.portkit.integration.DockerClient;
import local.portkit.model.ServerRequest;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProvisioningServiceTest {
    @Test void skipsRetainedProjectsAndStoppedContainers(@org.junit.jupiter.api.io.TempDir java.nio.file.Path root) throws Exception {
        var inventory=new com.fasterxml.jackson.databind.ObjectMapper().createArrayNode();
        inventory.addObject().put("port","5432").put("state","exited");
        java.nio.file.Files.createDirectory(root.resolve("postgres-5433"));
        var ports=new PortAllocator(inventory,null);
        var request=new ServerRequest("postgres",null,"env");
        var assigned=ports.allocate(request,root);
        assertTrue(assigned.port()>=5434);
        assertTrue(ports.allocate(request,root).port()>assigned.port());
        var explicit=new ServerRequest("postgres",5433,"env");
        assertEquals(explicit,ports.allocate(explicit,root));
    }
    @Test void validatesBeforeCallingDocker() {
        var engine=mock(ServerService.class);
        var service=new ProvisioningService(engine,mock(DockerClient.class),new com.fasterxml.jackson.databind.ObjectMapper());
        for(var input:java.util.List.of(new ServerRequest("../outside",5432,"spring-boot"),
                new ServerRequest("postgres",65536,"spring-boot"),
                new ServerRequest("postgres",0,"spring-boot"),
                new ServerRequest("postgres",5432,"bad")))
            assertThrows(IllegalArgumentException.class,()->service.create(input));
        verifyNoInteractions(engine);
    }
    @Test void mapsCustomPort() {
        assertEquals("postgres:15433",ServiceCatalog.spec(new ServerRequest("postgres",15433,"spring-boot")));
    }
}
