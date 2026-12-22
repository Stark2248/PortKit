package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import local.portkit.integration.DockerClient;
import local.portkit.model.ServerRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class RedisInsightTest {
    private final ObjectMapper json=new ObjectMapper();
    private final DockerClient docker=new DockerClient();
    private final ServerService servers=new ServerService(json,docker);

    @Test void internalRedisInsightConnectionDoesNotPreventAutoStop() {
        String metrics="eth0: 123 0\nlocal_address\n0: 0100007F:18EB 0100007F:CAFE 01 \n";
        var last=IdleTimer.sample(null,"start",metrics,6379,0);
        assertFalse(last.busy());
        assertEquals(3590000,IdleTimer.sample(last,"start",metrics,6379,10000).remaining());
        assertEquals(3600000,IdleTimer.sample(last,"start",metrics.replace("123","124"),6379,10000).remaining());
        assertTrue(IdleTimer.sample(last,"start",metrics+"1: 020011AC:18EB 010011AC:CAFE 01 \n",6379,10000).busy());
    }

    @Test void redisKeepsDatabasePortAndUsesPrivateUiPort() throws Exception {
        var config=json.readTree(Templates.compose(new ServerRequest("redis",16379,"env"))).at("/services/redis");
        assertEquals("127.0.0.1::5540",config.at("/ports/1").asText());
        assertEquals("127.0.0.1",config.at("/environment/RI_REDIS_HOST").asText());
        assertEquals("PortKit Redis 16379",config.at("/environment/RI_REDIS_ALIAS").asText());
        assertFalse(config.path("environment").has("RI_ACCEPT_TERMS_AND_CONDITIONS"));
        assertEquals("redis:/var/lib/redis",config.at("/volumes/0").asText());
    }

    @Test @EnabledIfSystemProperty(named="redis.ui.test",matches="true")
    void writeAndRestart(@TempDir Path folder) throws Exception {
        int port;
        try(var socket=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))) { port=socket.getLocalPort(); }
        Path dir=folder.toRealPath();
        String config=Templates.compose(List.of(new ServerRequest("redis",port,"env")),json);
        String volume=null;
        try {
            docker.compose(dir,config,"up");
            var row=check(dir);
            volume=servers.verifiedVolume(row);
            String id=row.get("id").asText();
            try(var socket=new Socket("127.0.0.1",port)) {
                socket.setSoTimeout(5000);
                socket.getOutputStream().write("SET portkit-check writable\r\n".getBytes(StandardCharsets.US_ASCII));
                assertEquals("+OK",new BufferedReader(new InputStreamReader(socket.getInputStream())).readLine());
            }
            servers.action(id,"enable");
            var rows=servers.action(id,"restart");
            assertTrue(java.util.stream.StreamSupport.stream(rows.spliterator(),false)
                .anyMatch(r->id.equals(r.path("id").asText()) && r.path("enabled").asBoolean()));
            var current=servers.list().get(id);
            assertNotEquals(row.path("started"),current.path("started"));
            assertEquals(volume,servers.verifiedVolume(current));
            assertEquals(port,current.path("port").asInt());
            for(int i=0;i<60 && !current.has("redisInsightUrl");i++) {
                Thread.sleep(1000);
                current=servers.list().get(id);
            }
            check(dir);
            assertEquals("writable",docker.call("exec",id,"redis-cli","get","portkit-check"));
            servers.action(id,"stop");
            assertFalse(servers.list().get(id).has("redisInsightUrl"));
            docker.compose(dir,config,"up");
            var restarted=check(dir);
            assertEquals("writable",docker.call("exec",restarted.get("id").asText(),"redis-cli","get","portkit-check"));
        } finally {
            docker.compose(dir,config,"down");
            if(volume!=null) docker.call("volume","rm",volume);
        }
    }

    private ObjectNode check(Path dir) throws Exception {
        var row=servers.list().values().stream().filter(r->dir.toString().equals(r.path("dir").asText()))
            .findFirst().orElseThrow();
        String url=row.path("redisInsightUrl").asText();
        assertTrue(url.startsWith("http://127.0.0.1:"));
        for(String path:List.of("","api/health/")) {
            var conn=(HttpURLConnection)URI.create(url+path).toURL().openConnection(Proxy.NO_PROXY);
            conn.setReadTimeout(5000);
            assertEquals(200,conn.getResponseCode());
            conn.disconnect();
        }
        return row;
    }
}
