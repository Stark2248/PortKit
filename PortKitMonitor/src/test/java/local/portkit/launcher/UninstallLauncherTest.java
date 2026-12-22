package local.portkit.launcher;

import local.portkit.service.UninstallService;
import java.io.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UninstallLauncherTest {
    final UninstallService service = mock(UninstallService.class);
    boolean run(String text) throws IOException {
        return UninstallLauncher.console(new BufferedReader(new StringReader(text)),service);
    }
    @Test void keepIsDefaultAndNoInputCancels() throws Exception {
        assertTrue(run("\n"));
        assertTrue(run("keep\n"));
        assertFalse(run("cancel\n"));
        assertFalse(run(""));
        assertFalse(run("yes\n"));
        verifyNoInteractions(service);
    }
    @Test void exactSecondConfirmationRequired() throws Exception {
        var plan = List.of(new UninstallService.Target("vol","date","id","1234","postgres"));
        when(service.preview()).thenReturn(plan);
        assertFalse(run("d\n"));
        assertFalse(run("d\nDELETE 2\n"));
        assertFalse(run("d\nyes\n"));
        verify(service,never()).delete(any());
        assertTrue(run("d\nDELETE 1\n"));
        verify(service).delete(plan);
    }
}
