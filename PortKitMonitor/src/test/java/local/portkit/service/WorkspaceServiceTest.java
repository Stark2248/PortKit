package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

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

        // Moving to Billing removes it from Microbase Project
        service.assign("kafka-1", billing.id());
        assertEquals(List.of(), service.serverIds(micro.id()));
        assertEquals(List.of("kafka-1"), service.serverIds(billing.id()));

        // Update keeps assigned servers intact
        var renamed = service.update(billing.id(), new WorkspaceService.WorkspaceRequest("Billing Core", "Payments", "#059669"));
        assertEquals("Billing Core", renamed.name());
        assertEquals(List.of("kafka-1"), renamed.serverIds());

        // Persists across monitor restart
        var reloaded = new WorkspaceService(json, file);
        assertEquals(2, reloaded.list().size());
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
