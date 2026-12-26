package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Path;
import java.util.*;
import local.portkit.integration.*;
import local.portkit.model.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ResourceMonitorTest {
    @Test void persistedUsageSurvivesRestartAndSeparatesWindows() throws Exception {
        String id = "a".repeat(64);
        long day = 86_400_000L, now = 100 * day + 5000;
        var store = new UsageStore(dir);
        for (long t : new long[]{now - 31*day, now - 30*day - 1, now - 8*day, now - 10000, now}) {
            assertTrue(store.append(Map.of(id, new ResourceMonitor.Point(t,2d,null,7d,0,true)), t));
        }
        assertFalse(java.nio.file.Files.exists(dir.resolve("69-" + id + ".v1")));
        var restarted = new UsageStore(dir);
        assertEquals(2, restarted.read(id,10080,now).samples());
        assertEquals(3, restarted.read(id,43200,now).samples());
        assertEquals(0, restarted.read("b".repeat(64),43200,now).samples());
        assertThrows(IllegalArgumentException.class, () -> restarted.read("../other",5,now));
        assertThrows(IllegalArgumentException.class, () -> restarted.read(id,43201,now));
        assertTrue(restarted.append(Map.of(id, new ResourceMonitor.Point(now+5000,null,null,null,0,false)),now+5000));
        assertTrue(restarted.append(Map.of(id, new ResourceMonitor.Point(now+15000,8d,null,null,0,true)),now+15000));
        var result = new UsageStore(dir).read(id,5,now+15000);
        assertEquals(20000, result.observedMs());
        assertEquals(10000, result.runningMs());
        assertEquals(1, result.starts());
        assertEquals(4d, result.averageCpu());
        assertNull(result.averageMemory());
    }

    @Test void monitorReloadsSavedSamples() {
        String id = "c".repeat(64);
        var monitor = new ResourceMonitor(null,null,alerts(),new UsageStore(dir));
        monitor.accept(Map.of(id,row(id)),Map.of(),null,System.currentTimeMillis());
        var reopened = new ResourceMonitor(null,null,alerts(),new UsageStore(dir));
        assertEquals(1, reopened.usage(id,43200).samples());
    }

    @Test void usageExcludesGapsAndMissingMetrics() {
        var result = ServiceUsage.summarize(List.of(
            new ResourceMonitor.Point(0,null,null,50d,0,false),
            new ResourceMonitor.Point(10000,2d,10d,null,0,true),
            new ResourceMonitor.Point(20000,null,null,null,0,true),
            new ResourceMonitor.Point(30000,null,null,null,0,false),
            new ResourceMonitor.Point(90000,6d,20d,null,0,true)));
        assertEquals(30000, result.observedMs());
        assertEquals(20000, result.runningMs());
        assertEquals(1, result.starts());
        assertEquals(90000L, result.lastRunning());
        assertEquals(4d, result.averageCpu());
        assertEquals(6d, result.peakCpu());
        assertEquals(15d, result.averageMemory());
        assertEquals(20d, result.peakMemory());
        assertEquals(50d, result.peakDisk());
        assertNull(ServiceUsage.summarize(List.of()).averageCpu());
    }

    final ObjectMapper json=new ObjectMapper();
    @TempDir Path dir;
    ResourceAlerts alerts() { return new ResourceAlerts(json,dir.resolve("rules.json")); }
    ResourceAlerts.Settings memory(int seconds) {
        return new ResourceAlerts.Settings(seconds,Map.of("memory",new ResourceAlerts.Limits(80d,100d)));
    }
    ObjectNode row(String id) {
        return json.createObjectNode().put("id",id).put("service","redis").put("state","running").put("port","7000");
    }

    @Test void delayEscalationRecoveryPersistenceAndGaps() {
        var book=alerts();
        book.configure("all",memory(30),0);
        int time=0;
        for(double sample:new double[]{90,90,90,90,105,105,105,105,105,96}) {
            book.observe("all","All","memory",sample,time);
            time+=10000;
        }
        assertEquals(2,book.events.size());
        assertEquals("critical",book.events.getFirst().level());
        book.observe("all","All","memory",null,time);
        assertEquals(1,book.active.size());
        book.observe("all","All","memory",70d,time+10000);
        assertEquals("resolved",book.events.getFirst().level());
        assertNull(book.save());
        var loaded=alerts();
        assertEquals(memory(30),loaded.settings.get("all"));
        assertEquals(3,loaded.events.size());
        loaded.observe("all","All","memory",120d,200000);
        loaded.observe("all","All","memory",120d,240000);
        assertTrue(loaded.active.isEmpty());
        assertThrows(IllegalArgumentException.class,()->loaded.configure("all",
            new ResourceAlerts.Settings(30,Map.of("cpu",new ResourceAlerts.Limits(5d,1d))),0));
    }

    @Test void distinctMembersAndVolumesPartialSamplesAndStop() {
        var book=alerts();
        var monitor=new ResourceMonitor(null,null,book,new UsageStore(dir));
        var rows=Map.of("a",row("a").put("companionId","b").put("companionRunning",true),"c",row("c"));
        var usage=new DockerMetrics.Usage(10,35);
        var layer=new DockerMetrics.Layer(1,Set.of("shared"));
        long now=System.currentTimeMillis();
        var df=new DockerMetrics.Storage(now,Map.of("a",layer,"b",layer,"c",layer),Map.of("shared",5d));
        monitor.configure("all",memory(0));
        monitor.accept(rows,Map.of("a",usage,"c",usage),df,now);
        assertNull(monitor.overview().current().get("all").memory());
        assertTrue(book.active.isEmpty());
        monitor.configure("a",new ResourceAlerts.Settings(0,Map.of("cpu",new ResourceAlerts.Limits(15d,null))));
        monitor.accept(rows,Map.of("a",usage,"b",usage,"c",usage,"outside",usage),df,now+10000);
        var current=monitor.overview().current();
        assertEquals(105d,current.get("all").memory());
        assertEquals(70d,current.get("a").memory());
        assertEquals(8d,current.get("all").disk());
        assertEquals(2,book.active.size());
        assertEquals(2,monitor.history("a",5).size());
        rows.get("a").put("state","exited").put("companionRunning",false);
        monitor.accept(rows,Map.of("c",usage),df,now+20000);
        assertTrue(book.active.isEmpty());
        assertEquals(35d,monitor.overview().current().get("all").memory());
    }

    @Test void diskRequiresAnotherScanAndSettingsSurviveRestart() {
        var book=alerts();
        var monitor=new ResourceMonitor(null,null,book,new UsageStore(dir));
        var rows=Map.of("a",row("a"));
        var layers=Map.of("a",new DockerMetrics.Layer(40,Set.of()));
        var first=new DockerMetrics.Storage(1000,layers,Map.of());
        monitor.accept(rows,Map.of(),first,1000);
        var config=new ResourceAlerts.Settings(60,Map.of("disk",new ResourceAlerts.Limits(30d,null)));
        monitor.configure("a",config);
        assertEquals(config,alerts().settings.get("a"));
        var second=new DockerMetrics.Storage(301000,layers,Map.of());
        monitor.accept(rows,Map.of(),second,301000);
        monitor.accept(rows,Map.of(),second,371000);
        assertTrue(book.active.isEmpty());
        monitor.accept(rows,Map.of(),new DockerMetrics.Storage(601000,layers,Map.of()),601000);
        assertEquals("disk",book.events.getFirst().metric());
        assertEquals(1,alerts().active.size());
        monitor.accept(Map.of(),Map.of(),null,610000);
        assertTrue(alerts().settings.isEmpty());
        assertEquals("removed",alerts().events.getFirst().level());
    }

    @Test void dockerFormats() throws Exception {
        var docker=mock(DockerClient.class);
        var metrics=new DockerMetrics(docker,json);
        when(docker.call("stats","--no-stream","--no-trunc","--format","{{json .}}","abc"))
            .thenReturn("""
                {"ID":"abc","CPUPerc":"125.55%","MemUsage":"1.5GiB / 4GiB"}
                """);
        when(docker.call("system","df","-v","--format","json")).thenReturn("""
            {"Containers":[{"ID":"abc","Size":"1MB","LocalVolumes":"1","Mounts":"data"}],
             "Volumes":[{"Name":"data","Size":"2GB"}]}
            """);
        assertEquals(new DockerMetrics.Usage(125.55,1536),metrics.stats(Set.of("abc")).get("abc"));
        assertEquals(2001000000d/1048576,metrics.storage(Set.of("abc")).total(Set.of("abc")));
    }

    @Test @EnabledIfSystemProperty(named="metrics.docker.test",matches="true")
    void liveMetrics() throws Exception {
        var docker=new DockerClient();
        var servers=new ServerService(json,docker);
        var service=new ProvisioningService(servers,docker,json);
        var server=service.custom(new CustomImageRequest("nginx","alpine",80,null,true),UUID.randomUUID());
        String id=server.path("id").asText();
        var monitor=new ResourceMonitor(servers,new DockerMetrics(docker,json),alerts(),new UsageStore(dir));
        try {
            monitor.sample();
            var low=new ResourceAlerts.Settings(0,Map.of("memory",new ResourceAlerts.Limits(null,0.01)));
            monitor.configure(id,low);
            monitor.configure("all",low);
            monitor.sample();
            var overview=monitor.overview();
            assertNull(overview.error());
            assertTrue(overview.current().get(id).memory()>0);
            assertNotNull(overview.current().get(id).disk());
            assertTrue(overview.active().stream().anyMatch(e->e.id().equals(id)));
            assertTrue(overview.active().stream().anyMatch(e->e.id().equals("all")));
            assertEquals(2,monitor.history(id,5).size());
        } finally {
            monitor.stop();
            servers.drop(id,new DropRequest(true,server.path("port").asText(),false,""));
        }
    }
}
