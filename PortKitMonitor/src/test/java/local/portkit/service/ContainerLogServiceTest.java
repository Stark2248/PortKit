package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.integration.DockerLogs;
import java.util.*;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ContainerLogServiceTest {
    private final ServerService servers=mock(ServerService.class);
    private final DockerLogs logs=mock(DockerLogs.class);
    private final ContainerLogService service=new ContainerLogService(servers,logs);
    private final String id="a".repeat(64);

    @Test void rejectsUnmanagedOrMalformedIds() {
        assertThrows(IllegalArgumentException.class,()->service.stream("--help",b->{}));
        verifyNoInteractions(servers);
        when(servers.list()).thenReturn(Map.of());
        assertThrows(IllegalArgumentException.class,()->service.stream(id,b->{}));
        verifyNoInteractions(logs);
    }

    @Test void followsRunningOnlyAndReleasesSlotAfterDisconnect() throws Exception {
        var row=new ObjectMapper().createObjectNode().put("state","running");
        when(servers.list()).thenReturn(Map.of(id,row));
        for(int i=0;i<10;i++)
            assertThrows(IOException.class,()->service.stream(id,b->{throw new IOException();}));
        var states=new ArrayList<String>();
        service.stream(id,b->states.add(b.state()));
        verify(logs).read(eq(id),eq(true),any());
        assertEquals(List.of("live","ended"),states);
        row.put("state","exited");
        service.stream(id,b->states.add(b.state()));
        verify(logs).read(eq(id),eq(false),any());
        assertEquals("history",states.getLast());
    }
}
