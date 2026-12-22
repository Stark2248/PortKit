package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.integration.DockerClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import java.net.*;
import java.net.http.*;
import java.io.*;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfSystemProperty(named="logs.docker.test",matches="true")
class ContainerLogIntegrationTest {
    @Autowired ServerService servers;
    @Autowired DockerClient docker;
    @Autowired ObjectMapper json;
    @LocalServerPort int port;
    private final HttpClient http=HttpClient.newHttpClient();

    private HttpRequest request(String id) {
        String base="http://127.0.0.1:"+port;
        return HttpRequest.newBuilder(URI.create(base+"/api/servers/"+id+"/logs"))
            .header("Origin",base).header("X-PortKit","monitor").timeout(Duration.ofSeconds(15))
            .POST(HttpRequest.BodyPublishers.ofString("{}")).build();
    }

    private boolean following(String id) {
        return ProcessHandle.current().children().anyMatch(p->{
            var args=Arrays.asList(p.info().arguments().orElse(new String[0]));
            return args.contains("--follow") && args.contains(id);
        });
    }

    @Test @org.junit.jupiter.api.Timeout(100)
    void streamsOnlyTheRequestedContainer(@TempDir Path folder) throws Exception {
        Path dir=folder.toRealPath();
        var config=json.createObjectNode();
        var redis=config.putObject("services").putObject("redis").put("image","redis:7-alpine");
        redis.putArray("ports").add("127.0.0.1::6379");
        redis.putObject("labels").put("io.portkit.managed","true");
        redis.putArray("command").add("sh").add("-c").add(
            "echo initial; echo WARNING-on-stderr >&2; while [ ! -f /tmp/go ]; do sleep 0.1; done; echo live-marker; exec sleep 90");
        try {
            docker.compose(dir,config.toString(),"up");
            String id=servers.list().values().stream().filter(r->dir.toString().equals(r.path("dir").asText()))
                .findFirst().orElseThrow().path("id").asText();
            assertEquals(400,http.send(request("f".repeat(64)),HttpResponse.BodyHandlers.ofString()).statusCode());
            var response=http.send(request(id),HttpResponse.BodyHandlers.ofInputStream());
            assertEquals(200,response.statusCode());
            try(var input=new BufferedReader(new InputStreamReader(response.body()))) {
                assertEquals("live",json.readTree(input.readLine()).path("state").asText());
                String seen="";
                for(int i=0;i<6 && !(seen.contains("initial") && seen.contains("WARNING-on-stderr"));i++)
                    seen+=input.readLine();
                assertTrue(seen.contains("initial") && seen.contains("WARNING-on-stderr"),seen);
                docker.call("exec",id,"touch","/tmp/go");
                for(int i=0;i<6 && !seen.contains("live-marker");i++) seen+=input.readLine();
                assertTrue(seen.contains("live-marker"));
            }
            for(int i=0;i<24 && following(id);i++) Thread.sleep(500);
            assertFalse(following(id),"Follower still running after client closed");
            docker.call("stop",id);
            var history=http.send(request(id),HttpResponse.BodyHandlers.ofString());
            assertEquals(200,history.statusCode());
            assertTrue(history.body().contains("history") && history.body().contains("live-marker"));
        } finally { docker.compose(dir,config.toString(),"down"); }
    }
}
