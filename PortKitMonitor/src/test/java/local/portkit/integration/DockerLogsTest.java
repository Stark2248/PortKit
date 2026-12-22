package local.portkit.integration;

import java.io.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DockerLogsTest {
    @Test void stripsTerminalControlsAndBoundsLines() throws IOException {
        var reader=new StringReader("\033[31mERROR\033[0m\r\n"+"x".repeat(20000)+"\nlast");
        assertEquals("ERROR",DockerLogs.next(reader));
        assertEquals("x".repeat(16384)+" … [truncated]",DockerLogs.next(reader));
        assertEquals("last",DockerLogs.next(reader));
        assertNull(DockerLogs.next(reader));
    }
}
