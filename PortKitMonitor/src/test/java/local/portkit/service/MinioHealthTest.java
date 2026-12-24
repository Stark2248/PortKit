package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import local.portkit.integration.DockerClient;
import org.junit.jupiter.api.Test;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MinioHealthTest {
    @Test void probeRequiresReadyEndpointAndHttp200() throws Exception {
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var ready=new AtomicBoolean(true);
        server.createContext("/minio/health/ready",exchange->{
            int status=ready.get()?200:503;
            exchange.sendResponseHeaders(status,-1);
            exchange.close();
        });
        server.start();
        try {
            int port=server.getAddress().getPort();
            assertTrue(MinioHealth.ready(port));
            ready.set(false);
            assertFalse(MinioHealth.ready(port));
        } finally { server.stop(0); }
        assertFalse(MinioHealth.ready(1));
        assertFalse(MinioHealth.ready(0));
    }

    @Test void refreshNeverReportsBrokenMinIOAsHealthy() {
        var json=new ObjectMapper();
        var docker=mock(DockerClient.class);
        String id="d".repeat(64);
        var container=json.createObjectNode().put("Id",id);
        container.putObject("Config").putObject("Labels")
            .put("com.docker.compose.project.working_dir","/demo")
            .put("com.docker.compose.service","minio")
            .put("com.docker.compose.project",DockerClient.project("/demo"))
            .put("com.docker.compose.oneoff","False").put("io.portkit.managed","true");
        container.putObject("State").put("StartedAt","today").put("Status","running").putObject("Health").put("Status","healthy");
        container.putObject("HostConfig").putObject("PortBindings").putArray("9000/tcp").addObject()
            .put("HostIp","127.0.0.1").put("HostPort","19000");
        when(docker.call("ps","-aq","--no-trunc","--filter","label=com.docker.compose.project","--filter","name=portkit-")).thenReturn(id);
        when(docker.call("inspect","--type","container",id)).thenReturn("["+container+"]");
        var engine=new ServerService(json,docker) { @Override boolean minioReady(int port){return false;} };
        assertEquals("unhealthy",engine.refresh().path(0).path("health").asText());
        ((com.fasterxml.jackson.databind.node.ObjectNode)container.get("State")).put("StartedAt",java.time.Instant.now().toString());
        when(docker.call("inspect","--type","container",id)).thenReturn("["+container+"]");
        assertEquals("starting",engine.list().get(id).path("health").asText());
    }

    @Test void templatesPinMutableImages() throws Exception {
        var json=new ObjectMapper();
        var minio=json.readTree(Templates.compose(new local.portkit.model.ServerRequest("minio",19000,"env")));
        assertEquals("chainguard/minio@sha256:c993248207127cc1e7d551822093bfc1c23b11b23fa27dea9b97544de95571b7",
            minio.at("/services/minio/image").asText());
        assertFalse(minio.at("/services/minio").has("healthcheck"));
        var sql=json.readTree(Templates.compose(new local.portkit.model.ServerRequest("sqlserver",14330,"env")));
        assertEquals("mcr.microsoft.com/mssql/server:2022-CU28-GDR1-ubuntu-22.04",sql.at("/services/sqlserver/image").asText());
    }
}
