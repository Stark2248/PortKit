package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import static org.mockito.Mockito.*;

import static org.junit.jupiter.api.Assertions.*;

class WorkspaceServiceTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void createUpdateAssignMoveUnassignDeleteAndPersist(@TempDir Path temp) {
        Path file = temp.resolve("portkit-workspaces.json");
        var service = new WorkspaceService(json, file);

        var micro = service.create(new WorkspaceService.WorkspaceRequest("  Microbase Project  ", "Event services", "#2563EB"));
        var billing = service.create(new WorkspaceService.WorkspaceRequest("Billing", "", null));

        assertEquals("Microbase Project", micro.name());
        assertEquals("Event services", micro.description());
        assertEquals("#2563eb", micro.color());
        assertEquals("#6355d8", billing.color());
        assertEquals(2, service.list().size());

        // Assign Kafka to Microbase Project
        service.assign("kafka-1", micro.id());
        assertEquals(List.of("kafka-1"), service.serverIds(micro.id()));
        assertEquals(List.of(), service.serverIds(billing.id()));

        // Linking is additive and idempotent.
        service.assign("kafka-1", billing.id());
        service.assign("kafka-1", billing.id());
        assertEquals(List.of("kafka-1"), service.serverIds(micro.id()));
        assertEquals(List.of("kafka-1"), service.serverIds(billing.id()));

        // Update keeps assigned servers intact
        var renamed = service.update(billing.id(), new WorkspaceService.WorkspaceRequest("Billing Core", "Payments", "#059669"));
        assertEquals("Billing Core", renamed.name());
        assertEquals(List.of("kafka-1"), renamed.serverIds());

        // Persists across monitor restart
        var reloaded = new WorkspaceService(json, file);
        assertEquals(2, reloaded.list().size());
        assertEquals(List.of("kafka-1"), reloaded.serverIds(billing.id()));
        assertEquals(List.of("kafka-1"), reloaded.serverIds(micro.id()));
        reloaded.assign("kafka-1", micro.id(), true);
        assertTrue(reloaded.serverIds(micro.id()).isEmpty());
        assertEquals(List.of("kafka-1"), reloaded.serverIds(billing.id()));

        // Unassign removes from all workspaces
        reloaded.assign("kafka-1", null);
        assertEquals(List.of(), reloaded.serverIds(billing.id()));

        // Delete removes workspace only
        reloaded.delete(micro.id());
        assertEquals(1, reloaded.list().size());
        assertEquals("Billing Core", reloaded.list().getFirst().name());
    }

    @Test
    void keepsSharedServerUntilLastStopAndReclaimsWithoutRestart(@TempDir Path temp) {
        Path file = temp.resolve("portkit-workspaces.json");
        var service = new WorkspaceService(json, file);
        String a = service.create(new WorkspaceService.WorkspaceRequest("Orders", "", null)).id();
        String b = service.create(new WorkspaceService.WorkspaceRequest("Billing", "", null)).id();
        service.assign("kafka", a);
        service.assign("kafka", b);
        service.assign("db", a);
        var servers = mock(ServerService.class);
        var kafka = json.createObjectNode().put("state", "running");
        when(servers.list()).thenReturn(Map.of("kafka", kafka, "db", json.createObjectNode().put("state","running")));
        assertThrows(IllegalArgumentException.class, () -> service.change(b,"stop",List.of("db"),servers));
        var result = service.change(a,"stop",List.of("db","kafka"),servers);
        assertEquals(List.of("kafka"), result.keptRunning());
        verify(servers).action("db","stop");
        service.change(a,"start",List.of("kafka"),servers);
        assertEquals(List.of("kafka"), service.change(b,"stop",List.of("kafka"),servers).keptRunning());
        verify(servers, never()).action(eq("kafka"),anyString());
        var reopened = new WorkspaceService(json,file);
        reopened.change(a,"stop",List.of("kafka","kafka"),servers);
        verify(servers).action("kafka","stop");
        kafka.put("state","exited");
        reopened.change(b,"start",List.of("kafka"),servers);
        verify(servers).action("kafka","start");
    }

    @Test
    void olderMembershipsDefaultToProtected(@TempDir Path temp) throws Exception {
        Path file = temp.resolve("portkit-workspaces.json");
        java.nio.file.Files.writeString(file, """
            {"workspaces":[{"id":"old","name":"Consumer","serverIds":["kafka"]}]}
            """);
        var service = new WorkspaceService(json,file);
        String producer = service.create(new WorkspaceService.WorkspaceRequest("Producer","",null)).id();
        service.assign("kafka", producer);
        var servers = mock(ServerService.class);
        when(servers.list()).thenReturn(Map.of("kafka",json.createObjectNode().put("state","running")));
        assertEquals(List.of("kafka"),service.change(producer,"stop",List.of("kafka"),servers).keptRunning());
        verify(servers, never()).action(anyString(), anyString());
    }

    @Test
    void rejectsInvalidInputsAndDuplicateNames(@TempDir Path temp) {
        var service = new WorkspaceService(json, temp.resolve("portkit-workspaces.json"));
        var first = service.create(new WorkspaceService.WorkspaceRequest("Payments", "", "#6355d8"));

        assertThrows(IllegalArgumentException.class,
            () -> service.create(new WorkspaceService.WorkspaceRequest("   ", "", null)));
        assertThrows(IllegalArgumentException.class,
            () -> service.create(new WorkspaceService.WorkspaceRequest("payments", "", null)));
        assertThrows(IllegalArgumentException.class,
            () -> service.create(new WorkspaceService.WorkspaceRequest("Analytics", "", "not-a-color")));
        assertThrows(IllegalArgumentException.class,
            () -> service.create(new WorkspaceService.WorkspaceRequest("x".repeat(61), "", null)));
        assertThrows(IllegalArgumentException.class,
            () -> service.assign("", first.id()));
        assertThrows(IllegalArgumentException.class,
            () -> service.assign("srv-1", "missing-id"));
        assertThrows(IllegalArgumentException.class,
            () -> service.delete("missing-id"));
    }
}
