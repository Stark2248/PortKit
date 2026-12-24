package local.portkit.service;

import local.portkit.integration.DockerClient;
import local.portkit.model.DropRequest;
import local.portkit.model.ServerRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ServerServiceTest {
    private final ObjectMapper json=new ObjectMapper();
    static final String METRICS="eth0: 487 0 0\nlocal_address\n";
    private final String target="d".repeat(64),neighbor="e".repeat(64);
    private final DockerClient store=mock(DockerClient.class);
    private ServerService dropFixture(){
        var engine=spy(new ServerService(json,store));
        var row=json.createObjectNode().put("id",target).put("port","15439").put("dir","/demo")
            .put("service","postgres").put("state","running");
        doReturn(row).when(engine).identify(json.createObjectNode().put("index",1));
        doReturn(row.deepCopy().put("id",neighbor).put("port","15440").put("dir","/neighbor")).when(engine).identify(json.createObjectNode().put("index",2));
        when(store.call("ps","-aq","--no-trunc","--filter","label=com.docker.compose.project","--filter","name=portkit-")).thenReturn(target+"\n"+neighbor);
        when(store.call("inspect","--type","container",target,neighbor)).thenReturn("[{\"index\":1},{\"index\":2}]");
        return engine;
    }
    @Test void restartOnlyTargetsTheSelectedRunningServer(){
        var engine=dropFixture();
        engine.action(target,"enable");
        var rows=engine.action(target,"restart");
        assertTrue(rows.path(0).path("enabled").asBoolean());
        assertFalse(rows.path(1).path("enabled").asBoolean());
        verify(store).call("restart",target);
        verify(store,never()).call("restart",neighbor);
        verify(store,never()).call("rm",target);
        assertThrows(IllegalArgumentException.class,()->engine.action("a".repeat(64),"restart"));
        engine.list().get(neighbor).put("state","exited");
        assertThrows(IllegalArgumentException.class,()->engine.action(neighbor,"restart"));
        verify(store,never()).call("restart",neighbor);
    }
    @Test void dropRequiresConfirmationAndMatchingTarget(){
        var engine=dropFixture();
        assertThrows(IllegalArgumentException.class,()->engine.drop(target,new DropRequest(false,"15439",false,"")));
        assertThrows(IllegalArgumentException.class,()->engine.drop(target,new DropRequest(true,"15440",false,"")));
        assertThrows(IllegalArgumentException.class,()->engine.drop(target,new DropRequest(true,"15439",true,"15440")));
        verify(store,never()).call("stop",target);
        verify(store,never()).call("rm",target);
    }
    @Test void dropRetainsDataByDefault(){
        dropFixture().drop(target,new DropRequest(true,"15439",false,""));
        var order=inOrder(store);
        order.verify(store).call("stop",target);
        order.verify(store).call("rm",target);
        verify(store,never()).call("rm",neighbor);
        verify(store,never()).call("stop",neighbor);
        verify(store,never()).call("volume","rm",DockerClient.project("/demo")+"_postgres");
    }
    @Test void deleteOnlyVerifiedVolume(){
        var engine=dropFixture();
        String project=DockerClient.project("/demo"),volume=project+"_postgres";
        when(store.call("inspect","--type","container","--format","{{json .Mounts}}",target))
            .thenReturn("[{\"Type\":\"volume\",\"Name\":\""+volume+"\"}]");
        when(store.call("volume","inspect","--format","{{json .Labels}}",volume)).thenReturn("{}",
            "{\"com.docker.compose.project\":\""+project+"\",\"com.docker.compose.volume\":\"postgres\"}");
        assertThrows(IllegalStateException.class,()->engine.drop(target,new DropRequest(true,"15439",true,"15439")));
        verify(store,never()).call("rm",target);
        engine.drop(target,new DropRequest(true,"15439",true,"15439"));
        verify(store).call("volume","rm",volume);
    }
    @Test void recoversCreatedContainersAndStopsRestartingOnes() {
        var docker=mock(DockerClient.class);
        var engine=spy(new ServerService(json,docker));
        String id="a".repeat(64);
        var container=json.createObjectNode().put("Id",id);
        container.putObject("Config").putObject("Labels")
            .put("com.docker.compose.project.working_dir","/demo")
            .put("com.docker.compose.service","postgres")
            .put("com.docker.compose.project",DockerClient.project("/demo"))
            .put("com.docker.compose.oneoff","False").put("io.portkit.managed","true");
        container.putObject("State").put("StartedAt","today").put("Status","created");
        container.putObject("HostConfig").putObject("PortBindings").putArray("5432/tcp").addObject()
            .put("HostIp","127.0.0.1").put("HostPort","15432");
        var inventory=json.createArrayNode().add(container);
        when(docker.call("ps","-aq","--no-trunc","--filter","label=com.docker.compose.project","--filter","name=portkit-")).thenReturn(id);
        when(docker.call("inspect","--type","container",id)).thenAnswer(inv->inventory.toString());
        engine.action(id,"start");
        verify(docker).call("start",id);
        ((com.fasterxml.jackson.databind.node.ObjectNode)container.at("/State")).put("Status","restarting");
        engine.action(id,"stop");
        verify(docker).call("stop",id);
    }

    @Test void allKitsAndBindings() throws Exception {
        for(var entry:ServiceCatalog.SERVICES) for(String framework:ServiceCatalog.FRAMEWORKS.keySet()) {
            var request=new ServerRequest(entry.id(),15459,framework);
            var config=json.readTree(Templates.compose(request)).path("services").path(entry.id());
            assertEquals("127.0.0.1:15459:"+entry.port(),config.path("ports").get(0).asText());
            var kit=Templates.kit(request);
            assertTrue(kit.get("text").asText().contains("15459"));
            assertFalse(kit.toString().contains("{{"));
            assertFalse(kit.get("file").asText().isBlank());
        }
    }
    @Test void frameworkOrderIsStable() {
        assertEquals(java.util.List.of("spring-boot","spring-boot-yml","django","express","env","sqlalchemy","prisma","go","dotnet"),
            new java.util.ArrayList<>(ServiceCatalog.FRAMEWORKS.keySet()));
    }

    @Test void clientTrafficRestartAndGapsResetTimer() {
        var last=IdleTimer.sample(null,"start",METRICS,5432,0);
        var busy=IdleTimer.sample(last,"start",METRICS+"0: 00000000:1538 00000000:1111 01 ",5432,1000);
        assertTrue(busy.busy());
        assertEquals(3600000,busy.remaining());
        assertEquals(3600000,IdleTimer.sample(last,"start",METRICS.replace("487","488"),5432,1000).remaining());
        assertEquals(3600000,IdleTimer.sample(last,"new",METRICS,5432,1000).remaining());
        assertEquals(3600000,IdleTimer.sample(last,"start",METRICS,5432,100000).remaining());
        assertThrows(IllegalStateException.class,()->IdleTimer.sample(last,"start","",5432,1));
    }
    @Test void onlySelectedContainerStopsAfterOneHour() throws Exception {
        var docker=mock(DockerClient.class);
        long[] clock={0};
        var engine=new ServerService(json,docker) { @Override long now(){return clock[0];} };
        String id="a".repeat(64),other="b".repeat(64);
        var container=json.createObjectNode().put("Id",id);
        container.putObject("Config").putObject("Labels")
            .put("com.docker.compose.project.working_dir","/demo")
            .put("com.docker.compose.service","postgres")
            .put("com.docker.compose.project",DockerClient.project("/demo"))
            .put("com.docker.compose.oneoff","False").put("io.portkit.managed","true");
        container.putObject("State").put("StartedAt","today").put("Status","running").putObject("Health").put("Status","healthy");
        container.putObject("HostConfig").putObject("PortBindings").putArray("5432/tcp").addObject()
            .put("HostIp","127.0.0.1").put("HostPort","15432");
        var second=container.deepCopy().put("Id",other);
        ((com.fasterxml.jackson.databind.node.ObjectNode)second.at("/Config/Labels"))
            .put("com.docker.compose.project.working_dir","/other").put("com.docker.compose.project",DockerClient.project("/other"));
        var inventory=json.createArrayNode().add(container).add(second);
        when(docker.call("ps","-aq","--no-trunc","--filter","label=com.docker.compose.project","--filter","name=portkit-")).thenReturn(id+"\n"+other);
        when(docker.call("inspect","--type","container",id,other)).thenReturn(inventory.toString());
        when(docker.call("exec",id,"cat","/proc/net/dev","/proc/net/tcp","/proc/net/tcp6")).thenReturn(METRICS);
        assertThrows(IllegalArgumentException.class,()->engine.action("c".repeat(64),"stop"));
        engine.action(id,"enable");
        for(clock[0]=15000;clock[0]<3600000;clock[0]+=15000)engine.refresh();
        verify(docker,never()).call("stop",id);
        engine.refresh();
        verify(docker).call("stop",id);
        verify(docker,never()).call("stop",other);
    }
}
