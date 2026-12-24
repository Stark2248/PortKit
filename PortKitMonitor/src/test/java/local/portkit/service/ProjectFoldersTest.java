package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.integration.DockerClient;
import local.portkit.model.DropRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ProjectFoldersTest {
    private final ObjectMapper json=new ObjectMapper();

    @Test void cleanupOnlyRemovesExpectedDirectChildManifest(@TempDir Path root) throws Exception {
        Path dir=Files.createDirectory(root.resolve("postgres-5432"));
        Files.writeString(dir.resolve("portkit.json"),"[\"postgres:5432\"]");
        assertTrue(ProjectFolders.cleanup(root,dir,json,"postgres","5432"));
        assertFalse(Files.exists(dir));
    }

    @Test void cleanupKeepsUnexpectedFilesAndWrongManifests(@TempDir Path root) throws Exception {
        Path dir=Files.createDirectory(root.resolve("postgres-5432"));
        Path manifest=dir.resolve("portkit.json");
        Files.writeString(manifest,"[\"postgres:5432\"]");
        Files.writeString(dir.resolve("notes.txt"),"keep");
        assertFalse(ProjectFolders.cleanup(root,dir,json,"postgres","5432"));
        Files.delete(dir.resolve("notes.txt"));
        Files.writeString(manifest,"[\"postgres:5433\"]");
        assertFalse(ProjectFolders.cleanup(root,dir,json,"postgres","5432"));
        Files.writeString(manifest,"[\"postgres:5432\"]");
        assertTrue(ProjectFolders.cleanup(root,dir,json,"postgres","5432"));
        assertFalse(Files.exists(manifest));
    }

    @Test void cleanupKeepsSymlinkedProject(@TempDir Path root) throws Exception {
        Path dir=Files.createDirectory(root.resolve("postgres-5432"));
        Path manifest=Files.writeString(dir.resolve("portkit.json"),"[\"postgres:5432\"]");
        Path nested=Files.createDirectory(root.resolve("nested"));
        try {
            Files.createSymbolicLink(nested.resolve("postgres-5432"),dir);
        } catch(FileSystemException ex) {
            if(System.getProperty("os.name").startsWith("Windows") && ex.getReason()!=null
                && ex.getReason().contains("A required privilege is not held by the client"))
                org.junit.jupiter.api.Assumptions.abort("Windows did not grant symbolic link creation privileges.");
            throw ex;
        }
        assertFalse(ProjectFolders.cleanup(root,nested.resolve("postgres-5432"),json,"postgres","5432"));
        assertTrue(Files.exists(manifest));
        assertTrue(ProjectFolders.cleanup(root,dir,json,"postgres","5432"));
        assertFalse(Files.exists(manifest));
    }

    @Test void dropWithDataDeletionFreesOnlyTheDashboardPort(@TempDir Path root) throws Exception {
        String id="d".repeat(64);
        String port="15439";
        Path dir=Files.createDirectory(root.resolve("postgres-"+port));
        Files.writeString(dir.resolve("portkit.json"),"[\"postgres:"+port+"\"]");
        Path cli=Files.createDirectory(root.resolve("cli-project"));
        Files.writeString(cli.resolve("portkit.json"),"[\"postgres:"+port+"\"]");
        var docker=mock(DockerClient.class);
        var engine=spy(new ServerService(json,docker));
        engine.projectsRoot=root;
        var row=json.createObjectNode().put("id",id).put("port",port).put("dir",dir.toString())
            .put("service","postgres").put("state","exited");
        doReturn(row).when(engine).identify(any());
        when(docker.call("ps","-aq","--no-trunc","--filter","label=com.docker.compose.project","--filter","name=portkit-")).thenReturn(id);
        when(docker.call("inspect","--type","container",id)).thenReturn("[{\"index\":1}]");
        String volume=DockerClient.project(dir.toString())+"_postgres";
        when(docker.call("inspect","--type","container","--format","{{json .Mounts}}",id))
            .thenReturn("[{\"Type\":\"volume\",\"Name\":\""+volume+"\"}]");
        when(docker.call("volume","inspect","--format","{{json .Labels}}",volume))
            .thenReturn("{\"com.docker.compose.project\":\""+DockerClient.project(dir.toString())+"\",\"com.docker.compose.volume\":\"postgres\"}");
        engine.drop(id,new DropRequest(true,port,true,port));
        assertFalse(Files.exists(dir),"Dashboard folder and its reserved port should be released");
        assertTrue(Files.exists(cli.resolve("portkit.json")),"CLI project manifest must survive");
    }

    @Test void dropKeepingDataStillReservesPort(@TempDir Path root) throws Exception {
        String id="d".repeat(64),port="15439";
        Path dir=Files.createDirectory(root.resolve("postgres-"+port));
        Files.writeString(dir.resolve("portkit.json"),"[\"postgres:"+port+"\"]");
        var docker=mock(DockerClient.class);
        var engine=spy(new ServerService(json,docker));
        engine.projectsRoot=root;
        var row=json.createObjectNode().put("id",id).put("port",port).put("dir",dir.toString())
            .put("service","postgres").put("state","exited");
        doReturn(row).when(engine).identify(any());
        when(docker.call("ps","-aq","--no-trunc","--filter","label=com.docker.compose.project","--filter","name=portkit-")).thenReturn(id);
        when(docker.call("inspect","--type","container",id)).thenReturn("[{\"index\":1}]");
        engine.drop(id,new DropRequest(true,port,false,""));
        assertTrue(Files.exists(dir.resolve("portkit.json")));
    }
}
