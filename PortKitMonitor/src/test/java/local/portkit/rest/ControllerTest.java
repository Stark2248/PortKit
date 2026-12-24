package local.portkit.rest;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.model.DropRequest;
import local.portkit.model.ProjectResult;
import local.portkit.model.ServerRequest;
import local.portkit.service.ProjectService;
import local.portkit.service.ProvisioningService;
import local.portkit.service.ServerService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ControllerTest {
    @Test void dashboardUsesJsonAndPreservesConflictStatus() throws Exception {
        var provisioning = mock(ProvisioningService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new ServerController(mock(ServerService.class), provisioning, mock(local.portkit.service.SnapshotService.class), mock(local.portkit.service.SeedService.class))).build();
        var request = new ServerRequest("redis", 6380, "env");
        when(provisioning.kit(request)).thenReturn(new ObjectMapper().createObjectNode().put("file", ".env.portkit"));
        when(provisioning.create(request)).thenThrow(new IllegalStateException("Port unavailable"));
        var payload = new ObjectMapper().writeValueAsString(request);
        mvc.perform(post("/api/kit").contentType(MediaType.APPLICATION_JSON).content(payload))
            .andExpect(status().isOk()).andExpect(jsonPath("$.file").value(".env.portkit"));
        mvc.perform(post("/api/servers").contentType(MediaType.APPLICATION_JSON).content(payload))
            .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("Port unavailable"));
    }

    @Test void dropUsesDedicatedConfirmationRoute() throws Exception {
        var servers = mock(ServerService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new ServerController(servers, mock(ProvisioningService.class), mock(local.portkit.service.SnapshotService.class), mock(local.portkit.service.SeedService.class))).build();
        String id = "a".repeat(64);
        var drop = new DropRequest(true,"15432",false,"");
        mvc.perform(post("/api/servers/{id}/drop",id).contentType(MediaType.APPLICATION_JSON)
            .content(new ObjectMapper().writeValueAsBytes(drop))).andExpect(status().isOk());
        verify(servers).drop(id,drop);
        verifyNoMoreInteractions(servers);
    }

    @Test void cliReceivesPlainTextAndExportMetadata() throws Exception {
        var projects = mock(ProjectService.class);
        var mvc = MockMvcBuilders.standaloneSetup(new ProjectController(projects)).build();
        when(projects.run("kit","demo","[]","env","")).thenReturn(new ProjectResult("settings",".env.portkit",null,null));
        mvc.perform(post("/api/project/kit").param("directory","demo").param("manifest","[]"))
            .andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_PLAIN))
            .andExpect(header().string("X-PortKit-File",".env.portkit")).andExpect(content().string("settings"));
        when(projects.run("drop-preview","demo","[]","env","redis"))
            .thenReturn(new ProjectResult("running",null,"abc","6380"));
        mvc.perform(post("/api/project/drop-preview").param("directory","demo").param("manifest","[]").param("service","redis"))
            .andExpect(header().string("X-PortKit-Id","abc")).andExpect(header().string("X-PortKit-Port","6380"))
            .andExpect(content().string("running"));
    }
}
