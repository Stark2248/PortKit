package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.integration.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SnapshotServiceTest {
    private final ObjectMapper json=new ObjectMapper();
    private final String id="d".repeat(64),dir="/demo",project=DockerClient.project(dir),port="15432";
    private final String volume=project+"_postgres",snapshot="portkit-snap-"+project.substring(8)+"-postgres-Before.v2";
    private final ServerService engine=mock(ServerService.class);
    private final ProjectService projects=mock(ProjectService.class);
    private final DockerClient docker=mock(DockerClient.class);
    private final VolumePaths paths=new VolumePaths(json,null);
    private final SnapshotService service=new SnapshotService(engine,projects,docker,new DockerMetrics(docker,json),json,paths);

    @BeforeEach void prepare() {
        // Like Docker: an unexpected question gets an empty answer.
        when(docker.call(any(String[].class))).thenReturn("");
        when(docker.call("system","df","-v","--format","json")).thenReturn("{\"Volumes\":[{\"Name\":\""+snapshot+"\",\"Size\":\"1MiB\"}]}");
        when(engine.verifiedVolume(any())).thenReturn(volume);
        state("running");
        space(100,10_000_000);
    }

    private void state(String state) {
        when(engine.list()).thenReturn(Map.of(id,json.createObjectNode().put("id",id).put("dir",dir).put("service","postgres").put("port",port).put("state",state)));
    }
    private void image(String image) { when(docker.call("inspect","--type","container","--format","{{.Config.Image}}",id)).thenReturn(image); }
    private void space(long used,long free) {
        for(String source:List.of(volume,snapshot)) when(docker.call("run","--rm","--pull","never","--network","none","-v",source+":/from:ro",
            SnapshotService.COPY_IMAGE,"sh","-c","du -sk /from | cut -f1; df -Pk /from | tail -1 | awk '{print $4}'")).thenReturn(used+"\n"+free);
    }
    private void haveSnapshot(String image) {
        when(docker.call("volume","ls","-q","--filter","name="+snapshot)).thenReturn(snapshot);
        when(docker.call("volume","ls","-q","--filter","label="+SnapshotService.LABEL+"=true")).thenReturn(snapshot);
        when(docker.call("volume","inspect",snapshot)).thenReturn("[{\"Name\":\""+snapshot+"\",\"CreatedAt\":\"2026-01-01\",\"Labels\":{\"io.portkit.snapshot\":\"true\","
            +"\"io.portkit.snapshot-service\":\"postgres\",\"io.portkit.snapshot-name\":\"Before.v2\",\"io.portkit.snapshot-image\":\""+image+"\"}}]");
    }
    private void haveSaved(String users) {
        when(docker.call("volume","ls","-q","--filter","label=io.portkit.managed=true")).thenReturn(volume);
        when(docker.call("volume","inspect",volume)).thenReturn("[{\"Name\":\""+volume+"\",\"Labels\":{\"io.portkit.managed\":\"true\","
            +"\"com.docker.compose.project\":\""+project+"\",\"com.docker.compose.volume\":\"postgres\"}}]");
        when(docker.call("ps","-aq","--no-trunc","--filter","volume="+volume)).thenReturn(users);
    }

    @Test void snapshotStopsCopiesAndRestarts() {
        image("postgres:16-alpine");
        service.create(id,"Before.v2");
        var order=inOrder(engine,docker);
        order.verify(engine).action(id,"stop");
        order.verify(engine).hold(id);
        order.verify(docker).call("volume","create","--label","io.portkit.snapshot=true","--label","io.portkit.snapshot-service=postgres",
            "--label","io.portkit.snapshot-image=postgres:16-alpine","--label","io.portkit.snapshot-port="+port,
            "--label","io.portkit.snapshot-name=Before.v2",snapshot);
        order.verify(docker).call("run","--rm","--pull","never","--network","none","-v",volume+":/from:ro","-v",snapshot+":/to",
            SnapshotService.COPY_IMAGE,"sh","-c","cp -a /from/. /to/");
        order.verify(engine).release(id);
        order.verify(engine).action(id,"start");
        service.create(id,null);
    }

    @Test void failedCopyRestartsServerAndRemovesOnlyTheNewCopy() {
        image("postgres:16-alpine");
        when(docker.call("run","--rm","--pull","never","--network","none","-v",volume+":/from:ro","-v",snapshot+":/to",
            SnapshotService.COPY_IMAGE,"sh","-c","cp -a /from/. /to/")).thenThrow(new IllegalStateException("disk"));
        assertThrows(IllegalStateException.class,()->service.create(id,"Before.v2"));
        verify(docker).call("volume","rm",snapshot);
        verify(docker,never()).call("volume","rm",volume);
        verify(engine).action(id,"start");
        verify(engine).release(id);
    }

    @Test void existingNameAndLowSpaceChangeNothing() {
        image("postgres:16-alpine");
        haveSnapshot("postgres:16-alpine");
        assertThrows(IllegalArgumentException.class,()->service.create(id,"Before.v2"));
        space(1_000_000,900_000);
        assertTrue(assertThrows(IllegalStateException.class,()->service.create(id,"other")).getMessage().contains("MiB"));
        assertThrows(IllegalStateException.class,()->service.restore(id,"Before.v2",port,false));
        for(String bad:List.of("a b","../x","-x","x".repeat(41))) assertThrows(IllegalArgumentException.class,()->service.create(id,bad));
        verify(engine,never()).action(any(),any());
        verify(docker,never()).call(eq("volume"),eq("rm"),anyString());
    }

    @Test void restoreAndResetKeepTheVolumeAndNeedThePort() {
        image("postgres:16-alpine");
        haveSnapshot("postgres:16-alpine");
        assertThrows(IllegalArgumentException.class,()->service.restore(id,"Before.v2","1",false));
        assertThrows(IllegalArgumentException.class,()->service.reset(id,null,false));
        assertThrows(IllegalArgumentException.class,()->service.restore(id,"missing",port,false));
        verify(engine,never()).action(any(),any());
        service.restore(id,"Before.v2",port,false);
        verify(docker).call("run","--rm","--pull","never","--network","none","-v",snapshot+":/from:ro","-v",volume+":/to",
            SnapshotService.COPY_IMAGE,"sh","-c",SnapshotService.RESTORE);
        service.reset(id,port,false);
        verify(docker).call("run","--rm","--pull","never","--network","none","-v",volume+":/to",
            SnapshotService.COPY_IMAGE,"sh","-c",SnapshotService.RESET);
        // Docker refuses to remove a volume that the stopped container still references.
        verify(docker,never()).call("volume","rm",volume);
        verify(engine,times(2)).action(id,"start");
    }

    @Test void restoreRefusesAnotherMajorVersionAndLeavesStoppedServersStopped() {
        haveSnapshot("postgres:16-alpine");
        image("postgres:17-alpine");
        assertThrows(IllegalStateException.class,()->service.restore(id,"Before.v2",port,false));
        image("postgres:16-alpine");
        state("exited");
        service.restore(id,"Before.v2",port,false);
        verify(engine,never()).action(any(),any());
    }

    @Test void savedDataListsOnlyDetachedVolumes() {
        haveSnapshot("postgres:16-alpine");
        haveSaved("container");
        var rows=service.inventory();
        assertEquals(1,rows.size());
        assertEquals("Before.v2",rows.path(0).path("label").asText());
        assertEquals(1.0,rows.path(0).path("size").asDouble());
        assertThrows(IllegalStateException.class,()->service.delete(volume,"postgres"));
        haveSaved("");
        paths.remember(dir);
        rows=service.inventory();
        assertEquals("saved",rows.path(1).path("kind").asText());
        assertEquals(dir,rows.path(1).path("dir").asText());
        assertFalse(rows.path(1).path("recreate").asBoolean());
    }

    @Test void deletionNeedsTheTypedNameAndReleasesTheDashboardFolder(@TempDir Path temp) throws Exception {
        haveSnapshot("postgres:16-alpine");
        assertThrows(IllegalArgumentException.class,()->service.delete(snapshot,"wrong"));
        service.delete(snapshot,"Before.v2");
        verify(docker).call("volume","rm",snapshot);
        Path folder=Files.createDirectory(temp.toRealPath().resolve("mysql@8.0-3307"));
        Files.writeString(folder.resolve("portkit.json"),"[\"mysql@8.0:3307\"]");
        service.projectsRoot=temp;
        paths.remember(folder.toString());
        String owner=DockerClient.project(folder.toString()),data=owner+"_mysql-8.0";
        when(docker.call("volume","inspect",data)).thenReturn("[{\"Name\":\""+data+"\",\"Labels\":{\"io.portkit.managed\":\"true\","
            +"\"com.docker.compose.project\":\""+owner+"\",\"com.docker.compose.volume\":\"mysql-8.0\"}}]");
        service.recreate(data);
        verify(projects).recreate(folder.toString());
        service.delete(data,"mysql-8.0");
        assertFalse(Files.exists(folder));
        assertThrows(IllegalArgumentException.class,()->service.delete("other-volume","other-volume"));
    }

    private String auto(String stamp) { return "portkit-snap-"+project.substring(8)+"-postgres-auto-"+stamp; }

    @Test void replacingDataKeepsACopyFirst() {
        image("postgres:16-alpine");
        service.reset(id,port,true);
        var order=inOrder(engine,docker);
        order.verify(engine).action(id,"stop");
        order.verify(docker).call(eq("run"),eq("--rm"),eq("--pull"),eq("never"),eq("--network"),eq("none"),eq("-v"),eq(volume+":/from:ro"),
            eq("-v"),startsWith(auto("")),eq(SnapshotService.COPY_IMAGE),eq("sh"),eq("-c"),eq("cp -a /from/. /to/"));
        order.verify(docker).call("run","--rm","--pull","never","--network","none","-v",volume+":/to",
            SnapshotService.COPY_IMAGE,"sh","-c",SnapshotService.RESET);
        order.verify(engine).action(id,"start");
    }

    @Test void failedCopyOrLowSpaceNeverReplacesData() {
        image("postgres:16-alpine");
        haveSnapshot("postgres:16-alpine");
        // Enough for the snapshot alone, but not for the snapshot and a copy of the current data.
        space(1_000_000,1_500_000);
        assertThrows(IllegalStateException.class,()->service.restore(id,"Before.v2",port,true));
        verify(engine,never()).action(any(),any());
        space(100,10_000_000);
        when(docker.call(eq("run"),eq("--rm"),eq("--pull"),eq("never"),eq("--network"),eq("none"),eq("-v"),eq(volume+":/from:ro"),
            eq("-v"),startsWith(auto("")),any(),any(),any(),any())).thenThrow(new IllegalStateException("disk"));
        assertThrows(IllegalStateException.class,()->service.reset(id,port,true));
        verify(docker,never()).call("run","--rm","--pull","never","--network","none","-v",volume+":/to",
            SnapshotService.COPY_IMAGE,"sh","-c",SnapshotService.RESET);
        verify(engine).action(id,"start");
    }

    @Test void onlyOldAutomaticCopiesOfThisServerAreRemoved() {
        image("postgres:16-alpine");
        String other="portkit-snap-"+"0".repeat(12)+"-postgres-auto-20200101-000000-000";
        var names=List.of(auto("20260101-000000-000"),auto("20260102-000000-000"),auto("20260103-000000-000"),
            auto("20260104-000000-000"),auto("20260105-000000-000"),other);
        when(docker.call("volume","ls","-q","--filter","label="+SnapshotService.AUTO+"=true")).thenReturn(String.join("\n",names));
        for(String name:names) when(docker.call("volume","inspect",name)).thenReturn("[{\"Name\":\""+name+"\",\"Labels\":{\"io.portkit.snapshot\":\"true\","
            +"\"io.portkit.snapshot-auto\":\""+!name.equals(names.get(1))+"\",\"io.portkit.snapshot-service\":\"postgres\"}}]");
        service.reset(id,port,true);
        verify(docker).call("volume","rm",names.get(0));
        verify(docker,times(1)).call(eq("volume"),eq("rm"),anyString());
    }

    @Test void successIsReportedOnlyWhenTheServerIsReady() {
        image("postgres:16-alpine");
        var running=json.createObjectNode().put("id",id).put("dir",dir).put("service","postgres").put("port",port).put("state","running");
        var starting=Map.of(id,running.deepCopy().put("health","starting"));
        var healthy=Map.of(id,running.deepCopy().put("health","healthy"));
        when(engine.list()).thenReturn(healthy,starting,starting,healthy);
        service.create(id,"one");
        verify(engine,times(4)).list();
        service.readyTimeout=java.time.Duration.ZERO;
        when(engine.list()).thenReturn(starting);
        assertTrue(assertThrows(IllegalStateException.class,()->service.create(id,"two")).getMessage().contains("not ready"));
        when(engine.list()).thenReturn(healthy,Map.of(id,running.deepCopy().put("state","exited").put("health","unhealthy")));
        assertThrows(IllegalStateException.class,()->service.create(id,"three"));
    }

    private void loads(int exit) {
        when(docker.call("version","--format","{{.Server.Arch}}")).thenReturn("arm64");
        when(docker.feed(eq("data file"),any(),any(String[].class))).thenReturn(new DockerClient.Fed(exit,""));
    }
    private Path archive(Path folder,String meta) throws Exception {
        return DataArchiveTest.write(folder.resolve("in.tar.gz"),DataArchiveTest.Entry.file(DataArchive.META,meta),DataArchiveTest.Entry.folder("data/"));
    }

    @Test void importChecksTheFileBeforeStoppingTheServer(@TempDir Path folder) throws Exception {
        image("postgres:16-alpine");
        loads(0);
        String good=DataArchiveTest.META;
        for(String bad:List.of(good.replace("\"postgres\"","\"mysql\""),good.replace(":16",":17"),good.replace("arm64","amd64"),"{}")) {
            Path file=archive(folder,bad);
            assertThrows(RuntimeException.class,()->service.load(id,file,port,true),bad);
        }
        Path file=archive(folder,good);
        assertThrows(IllegalArgumentException.class,()->service.load(id,file,"1",true));
        space(100,1000);
        assertThrows(IllegalStateException.class,()->service.load(id,file,port,false));
        verify(engine,never()).action(any(),any());
        space(100,10_000_000);
        service.load(id,file,port,true);
        var order=inOrder(engine,docker);
        order.verify(engine).action(id,"stop");
        order.verify(docker).call(eq("run"),eq("--rm"),eq("--pull"),eq("never"),eq("--network"),eq("none"),eq("-v"),eq(volume+":/from:ro"),
            eq("-v"),startsWith(auto("")),eq(SnapshotService.COPY_IMAGE),eq("sh"),eq("-c"),eq("cp -a /from/. /to/"));
        order.verify(docker).feed(eq("data file"),any(),eq("run"),eq("--rm"),eq("-i"),eq("--pull"),eq("never"),eq("--network"),eq("none"),
            eq("-v"),eq(volume+":/to"),eq(SnapshotService.COPY_IMAGE),eq("sh"),eq("-c"),eq(SnapshotService.IMPORT));
        order.verify(engine).action(id,"start");
        loads(1);
        assertTrue(assertThrows(IllegalStateException.class,()->service.load(id,file,port,true)).getMessage().contains("automatic snapshot"));
        verify(engine,times(2)).action(id,"start");
    }

    @Test void exportNeedsACompleteFileAndAlwaysRestarts(@TempDir Path folder) throws Exception {
        image("postgres:16-alpine");
        loads(0);
        Path good=archive(folder,DataArchiveTest.META),target=folder.resolve("out");
        when(docker.drain(eq(target),any(String[].class))).thenAnswer(call->{ Files.copy(good,target,StandardCopyOption.REPLACE_EXISTING); return true; });
        assertTrue(service.export(id,target).matches("postgres-[0-9]{8}-[0-9]{6}[.]portkit[.]tar[.]gz"));
        when(docker.drain(eq(target),any(String[].class))).thenAnswer(call->{ Files.writeString(target,"cut"); return true; });
        assertThrows(IllegalStateException.class,()->service.export(id,target));
        when(docker.drain(eq(target),any(String[].class))).thenReturn(false);
        assertThrows(IllegalStateException.class,()->service.export(id,target));
        verify(engine,times(3)).action(id,"start");
    }

    @Test void transferFilesAreRemovedAfterUse(@TempDir Path folder) throws Exception {
        var data=mock(SnapshotService.class);
        when(data.export(eq(id),any())).thenAnswer(call->{ Files.writeString(call.<Path>getArgument(1),"data"); return "postgres.portkit.tar.gz"; });
        var transfers=new TransferService(data,folder);
        var first=transfers.export(id);
        assertThrows(java.io.IOException.class,()->transfers.send(first.token(),new java.io.OutputStream() {
            public void write(int b) throws java.io.IOException { throw new java.io.IOException("closed"); }
        }));
        var out=new java.io.ByteArrayOutputStream();
        transfers.send(first.token(),out);
        assertEquals("data",out.toString());
        assertThrows(IllegalArgumentException.class,()->transfers.find(first.token()));
        var second=transfers.export(id);
        transfers.clock=java.time.Clock.offset(java.time.Clock.systemUTC(),TransferService.LIFETIME.plusMinutes(1));
        assertThrows(IllegalArgumentException.class,()->transfers.find(second.token()));
        when(data.load(any(),any(),any(),anyBoolean())).thenThrow(new IllegalStateException("bad"));
        assertThrows(IllegalStateException.class,()->transfers.load(id,new java.io.ByteArrayInputStream(new byte[9]),port,true));
        when(data.export(eq(id),any())).thenThrow(new IllegalStateException("no"));
        assertThrows(IllegalStateException.class,()->transfers.export(id));
        try(var files=Files.list(folder)) { assertEquals(0,files.count()); }
    }

    // The scripts run in Alpine. Running them on plain folders still proves what they keep and remove.
    @Test @DisabledOnOs(OS.WINDOWS) void scriptsReplaceEveryFileAndKeepOldDataWhenTheCopyFails(@TempDir Path root) throws Exception {
        Path from=Files.createDirectories(root.resolve("from/nested")).getParent(),to=Files.createDirectories(root.resolve("to/old")).getParent();
        Files.writeString(from.resolve("nested/new"),"new");
        Files.writeString(from.resolve(".hidden"),"h");
        Files.writeString(to.resolve("old/data"),"old");
        assertNotEquals(0,run(SnapshotService.RESTORE,root.resolve("missing"),to));
        assertEquals("old",Files.readString(to.resolve("old/data")));
        assertFalse(Files.exists(to.resolve(".portkit-restore")));
        assertEquals(0,run(SnapshotService.RESTORE,from,to));
        try(var files=Files.list(to)) { assertEquals(Set.of("nested",".hidden"),new HashSet<>(files.map(p->p.getFileName().toString()).toList())); }
        assertEquals("new",Files.readString(to.resolve("nested/new")));
        assertEquals(0,run(SnapshotService.RESET,from,to));
        try(var files=Files.list(to)) { assertEquals(0,files.count()); }
        assertTrue(Files.exists(from.resolve("nested/new")));
    }

    private static int run(String script,Path from,Path to) throws Exception {
        String local=script.replace("/from",from.toString()).replace("/to",to.toString());
        return new ProcessBuilder("sh","-c",local).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start().waitFor();
    }
}
