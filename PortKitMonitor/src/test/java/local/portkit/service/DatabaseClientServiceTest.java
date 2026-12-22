package local.portkit.service;

import local.portkit.integration.DesktopClients;
import local.portkit.model.ServerRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DatabaseClientServiceTest {
    final ObjectMapper json=new ObjectMapper();
    final ServerService engine=mock(ServerService.class);
    final DesktopClients desktop=new DesktopClients(json);
    final DatabaseClientService clients=new DatabaseClientService(engine,json,desktop);
    @Test void oracleConnectionAndKits() throws Exception {
        var row=json.createObjectNode().put("id","ora").put("port","11521").put("service","oracle")
            .put("state","running").put("health","healthy");
        when(engine.refresh()).thenReturn(json.createArrayNode().add(row));
        var c=clients.connection("ora");
        assertTrue(c.oracle());
        assertThrows(IllegalArgumentException.class,()->clients.pgAdminProfile("ora"));
        assertEquals("PORTKIT",c.user());
        assertTrue(c.dbeaverSpec().contains("11521/FREEPDB1"));
        assertFalse(clients.clients("oracle").containsKey("pgadmin"));
        assertThrows(IllegalArgumentException.class,()->clients.open("ora","pgadmin"));
        var request=new ServerRequest("oracle",11521,"spring-boot-yml");
        assertTrue(Templates.kit(request).get("text").asText().contains("jdbc:oracle:thin:@//127.0.0.1:11521/FREEPDB1"));
        assertEquals("127.0.0.1:11521:1521",json.readTree(Templates.compose(request)).at("/services/oracle/ports/0").asText());
    }

    @Test void livePostgresOnly() throws Exception {
        var row=json.createObjectNode().put("id","abc").put("port","15432").put("service","pgvector")
            .put("state","running").put("health","healthy");
        when(engine.refresh()).thenReturn(json.createArrayNode().add(row));
        var c=clients.connection("abc");
        assertEquals(15432,c.port());
        assertEquals("app",c.database());
        assertTrue(c.dbeaverSpec().contains("port=15432"));
        assertFalse(c.dbeaverSpec().contains("localdev"));
        assertFalse(c.profile().toString().contains("localdev"));
        assertEquals(c.profile(), clients.pgAdminProfile("abc"));
        assertThrows(IllegalArgumentException.class,()->clients.connection("missing"));
        row.put("state","exited");
        assertThrows(IllegalStateException.class,()->clients.connection("abc"));
        row.put("service","redis");
        assertThrows(IllegalArgumentException.class,()->clients.connection("abc"));
        assertThrows(IllegalArgumentException.class,()->clients.open("abc","unlisted"));
    }

    @Test @EnabledIfSystemProperty(named="pgadmin.test",matches="true")
    void registerTwiceInIsolatedDesktopProfile() throws Exception {
        Path data=Path.of("target/pgadmin-portkit-test").toRealPath();
        var c=new DesktopClients.Connection(15438,"app","app");
        desktop.register(data,c);
        desktop.register(data,c);
    }
}
