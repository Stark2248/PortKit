package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.integration.DockerClient;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class UninstallServiceTest {
    final DockerClient docker=mock(DockerClient.class);
    final UninstallService cleanup=new UninstallService(docker,new ObjectMapper());
    final String volume="portkit-0123456789ab_postgres";
    final String info="""
        [{"Name":"portkit-0123456789ab_postgres","CreatedAt":"date1","Labels":{
        "com.docker.compose.project":"portkit-0123456789ab","com.docker.compose.volume":"postgres",
        "io.portkit.managed":"true"}}]
        """;
    @BeforeEach void prepare() {
        when(docker.call("context","inspect","--format","{{.Endpoints.docker.Host}}")).thenReturn("unix:///var/run/docker.sock");
        when(docker.call("ps","-aq","--no-trunc","--filter","label=com.docker.compose.project","--filter","name=portkit-")).thenReturn("");
        when(docker.call("volume","ls","-q","--filter","label=io.portkit.managed=true")).thenReturn(volume);
        when(docker.call("volume","inspect",volume)).thenReturn(info);
        when(docker.call("ps","-aq","--no-trunc","--filter","volume="+volume)).thenReturn("");
    }
    @Test void confirmedDetachedVolumeOnly() {
        var plan=cleanup.preview();
        verify(docker,never()).call("volume","rm",volume);
        cleanup.delete(plan);
        verify(docker).call("volume","rm",volume);
    }
    @Test void replacementOrSharedVolumeStopsCleanup() {
        var plan=cleanup.preview();
        when(docker.call("volume","inspect",volume)).thenReturn(info.replace("date1","date2"));
        assertThrows(IllegalStateException.class,()->cleanup.delete(plan));
        when(docker.call("ps","-aq","--no-trunc","--filter","volume="+volume)).thenReturn("other");
        assertThrows(IllegalStateException.class,cleanup::preview);
        verify(docker,never()).call("volume","rm",volume);
    }
    @Test void unmarkedVolumeRejected() {
        when(docker.call("volume","inspect",volume)).thenReturn(info.replace("true","false"));
        assertThrows(IllegalStateException.class,cleanup::preview);
        verify(docker,never()).call("volume","rm",volume);
    }
    @Test void versionedAndCustomVolumesNeverBlockCleanup() {
        for(String part:java.util.List.of("mysql-8.0","files")) {
            String name="portkit-0123456789ab_"+part;
            when(docker.call("volume","ls","-q","--filter","label=io.portkit.managed=true")).thenReturn(name);
            when(docker.call("ps","-aq","--no-trunc","--filter","volume="+name)).thenReturn("");
            String labels=info.replace("postgres",part);
            when(docker.call("volume","inspect",name)).thenReturn(labels);
            if(part.equals("files")) {
                assertThrows(IllegalStateException.class,cleanup::preview);
                when(docker.call("volume","inspect",name)).thenReturn(labels.replace("\"io.portkit.managed\"","\"io.portkit.custom-volume\":\"true\",\"io.portkit.managed\""));
            }
            assertEquals(name,cleanup.preview().getFirst().volume());
        }
    }
}
