package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.integration.DockerClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfSystemProperty(named="shared.kafka.docker.test", matches="true")
class SharedKafkaDockerTest {
    @Test void lastWorkspaceStopsBroker(@TempDir Path temp) throws Exception {
        var docker = new DockerClient();
        var json = new ObjectMapper();
        var servers = new ServerService(json, docker);
        var workspaces = new WorkspaceService(json, temp.resolve("workspaces.json"));
        var producer = workspaces.create(new WorkspaceService.WorkspaceRequest("Orders", "", null));
        var consumer = workspaces.create(new WorkspaceService.WorkspaceRequest("Notifications", "", null));
        var dir = temp.toRealPath();
        var project = DockerClient.project(dir.toString());
        int port;
        try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            port = socket.getLocalPort();
        }
        String compose;
        try (var template = getClass().getResourceAsStream("/templates/kafka/compose.json")) {
            compose = new String(template.readAllBytes(), UTF_8).replace("{{port}}", Integer.toString(port));
        }
        var file = Files.writeString(dir.resolve("compose.json"), compose);
        String filter = "label=com.docker.compose.project=" + project;
        for (String type : List.of("container","network","volume"))
            assertTrue(docker.call(type,"ls","-q","--filter",filter).isBlank());
        System.out.println("Disposable Kafka project " + project + " port " + port);
        try {
            docker.compose(dir, compose, "up");
            String id = docker.call("ps","--no-trunc","-q","--filter",filter).trim();
            assertTrue(id.matches("[0-9a-f]{64}"));
            var ids = List.of(id);
            workspaces.assign(id, producer.id());
            workspaces.assign(id, consumer.id());
            for (var ws : List.of(producer,consumer))
                assertTrue(workspaces.change(ws.id(),"start",ids,servers).failed().isEmpty());
            String started = docker.call("inspect","-f","{{.State.StartedAt}}",id);
            String broker = "kafka:29092";
            docker.call("exec",id,"/opt/kafka/bin/kafka-topics.sh","--bootstrap-server",broker,
                "--create","--topic","orders","--partitions","1","--replication-factor","1");
            var sent = docker.feed(new ByteArrayInputStream("order-42\n".getBytes(UTF_8)),
                "exec","-i",id,"/opt/kafka/bin/kafka-console-producer.sh","--bootstrap-server",broker,"--topic","orders");
            assertEquals(0,sent.exit());
            System.out.println("Both workspaces linked. Produced order-42.");

            var first = workspaces.change(producer.id(),"stop",ids,servers);
            assertEquals(ids,first.keptRunning());
            assertTrue(first.failed().isEmpty());
            assertEquals("running",docker.call("inspect","-f","{{.State.Status}}",id).trim());
            assertEquals(started,docker.call("inspect","-f","{{.State.StartedAt}}",id));
            String received = docker.call("exec",id,"/opt/kafka/bin/kafka-console-consumer.sh",
                "--bootstrap-server",broker,"--topic","orders","--from-beginning","--max-messages","1","--timeout-ms","15000");
            assertTrue(received.lines().anyMatch("order-42"::equals));
            System.out.println("Orders stopped. Same broker running. Notifications consumed order-42.");

            var last = workspaces.change(consumer.id(),"stop",ids,servers);
            assertTrue(last.failed().isEmpty());
            assertTrue(last.keptRunning().isEmpty());
            assertEquals("exited",docker.call("inspect","-f","{{.State.Status}}",id).trim());
            System.out.println("Notifications stopped. Broker exited.");
        } finally {
            docker.call("compose","-p",project,"-f",file.toString(),"down","--volumes");
        }
    }
}
