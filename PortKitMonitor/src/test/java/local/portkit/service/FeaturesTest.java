package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.model.CustomImageRequest;
import local.portkit.model.ServerRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FeaturesTest {
    private final ObjectMapper json=new ObjectMapper();

    @Test void versionsSelectImagesAndIsolatedVolumes() throws Exception {
        var config=json.readTree(Templates.compose(List.of(
            new ServerRequest("postgres@17",5432,"env"),
            new ServerRequest("mysql@8.0",3307,"env"),
            new ServerRequest("mongodb@7.0",27018,"env")),json));
        assertEquals("postgres:17-alpine",config.at("/services/postgres/image").asText());
        assertEquals("mysql:8.0",config.at("/services/mysql/image").asText());
        assertEquals("mongo:7.0",config.at("/services/mongodb/image").asText());
        assertEquals("postgres-17",config.at("/services/postgres/labels/io.portkit.volume").asText());
        assertEquals("17",config.at("/services/postgres/labels/io.portkit.service-version").asText());
        assertTrue(config.at("/volumes/postgres-17").has("labels"));
        assertTrue(config.at("/services/postgres/volumes/0").asText().startsWith("postgres-17:"));
        // Legacy specs keep their original image and volume names.
        var legacy=json.readTree(Templates.compose(List.of(new ServerRequest("postgres",5432,"env")),json));
        assertEquals("postgres:16-alpine",legacy.at("/services/postgres/image").asText());
        assertEquals("postgres:/var/lib/postgresql/data",legacy.at("/services/postgres/volumes/0").asText());
        assertEquals("postgres",legacy.get("volumes").fieldNames().next());
        assertTrue(legacy.at("/volumes/postgres").has("labels"));
        assertThrows(IllegalArgumentException.class,()->
            ServiceCatalog.defaultPort(new ServerRequest("postgres@18",5432,"env")));
        assertThrows(IllegalArgumentException.class,()->ServiceCatalog.defaultPort(new ServerRequest("redis@8",6379,"env")));
    }

    @Test void versionedManifestAndVersionChangeGuard() throws Exception {
        String manifest="{\"formatVersion\":2,\"services\":[\"postgres@17:5432\"]}";
        var parsed=ProjectService.parseManifest(json.readTree(manifest),"env");
        assertEquals("postgres@17",parsed.requests().getFirst().service());
        assertEquals("postgres@17:5432",ServiceCatalog.spec(parsed.requests().getFirst()));
        var legacy=ProjectService.parse(json.readTree("[\"postgres:5432\"]"),"env");
        assertEquals("postgres:5432",ServiceCatalog.spec(legacy.getFirst()));
        assertThrows(IllegalArgumentException.class,()->ProjectService.parse(json.readTree("{\"formatVersion\":1}"),"env"));
    }

    @Test void customImageSupportsEnvironmentNamedVolumeAndCommand() throws Exception {
        var request=new CustomImageRequest("redis","7-alpine",6379,6380,true,
            Map.of("REDIS_PASSWORD","pa$HOME"),"custom-data","/data",List.of("redis-server","--appendonly","yes"));
        var image=CustomImage.validate(request);
        var compose=json.readTree(image.compose(6380));
        var service=compose.at("/services/custom");
        assertEquals("pa$$HOME",service.at("/environment/REDIS_PASSWORD").asText());
        assertEquals("custom-data:/data",service.at("/volumes/0").asText());
        assertEquals("redis-server",service.at("/command/0").asText());
        assertEquals("custom-data",service.at("/labels/io.portkit.volume").asText());
        assertEquals("true",compose.at("/volumes/custom-data/labels/io.portkit.managed").asText());
        assertEquals("127.0.0.1:6380:6379/tcp",service.at("/ports/0").asText());
        assertEquals("custom-data",CustomImage.volume(service.get("labels")));
        assertThrows(IllegalArgumentException.class,()->CustomImage.validate(
            new CustomImageRequest("redis","7-alpine",6379,null,true,Map.of("BAD\nKEY","x"),null,null,null)));
        assertThrows(IllegalArgumentException.class,()->CustomImage.validate(
            new CustomImageRequest("redis","7-alpine",6379,null,true,null,"data",null,null)));
        // A custom volume must never share a managed service's volume name.
        assertThrows(IllegalArgumentException.class,()->CustomImage.validate(
            new CustomImageRequest("redis","7-alpine",6379,null,true,null,"postgres","/data",null)));
        assertThrows(IllegalArgumentException.class,()->CustomImage.validate(
            new CustomImageRequest("redis","7-alpine",6379,null,true,null,"data","../etc",null)));
    }

    @Test void customManifestParsesAndIsExportedAsVersionedObject() throws Exception {
        String custom="{\"repository\":\"redis\",\"tag\":\"7-alpine\",\"containerPort\":6379,"
            +"\"environment\":{\"A\":\"1\"},\"volumeName\":\"cache\",\"volumePath\":\"/data\"}";
        var result=json.readTree(new ProjectService(null,null,null,json)
            .manifest(List.of("custom:6380"),null,custom,null));
        assertEquals(2,result.path("formatVersion").asInt());
        assertEquals("redis",result.at("/custom/repository").asText());
        var parsed=ProjectService.parseManifest(result,"env");
        assertEquals("custom:6380",ServiceCatalog.spec(parsed.requests().getFirst()));
        assertEquals("1",parsed.custom().environment().get("A"));
        assertEquals("cache",parsed.custom().volumeName());
    }

    @Test void projectCanMixCustomImagesWithManagedServices() throws Exception {
        String manifest="{\"formatVersion\":2,\"services\":[\"postgres:5432\",\"custom:8088\"],"
            +"\"custom\":{\"repository\":\"nginx\",\"tag\":\"alpine\",\"containerPort\":80,\"volumeName\":\"site\",\"volumePath\":\"/data\"}}";
        var parsed=ProjectService.parseManifest(json.readTree(manifest),"env");
        var config=json.readTree(Templates.compose(parsed.requests(),json,parsed.image(),"",null));
        assertEquals("127.0.0.1:8088:80/tcp",config.at("/services/custom/ports/0").asText());
        assertEquals("true",config.at("/volumes/site/labels/io.portkit.managed").asText());
        assertEquals("true",config.at("/volumes/site/labels/io.portkit.custom-volume").asText());
        assertTrue(config.at("/services").has("postgres"));
        assertTrue(Templates.kit(parsed.requests()).get("text").asText().contains("CUSTOM_ADDRESS=127.0.0.1:8088"));
        assertThrows(IllegalArgumentException.class,()->ProjectService.parse(json.readTree("[\"custom:8088\"]"),"env"));
    }

    @Test void versionChangeNeverLeavesExistingDataBehind(@TempDir Path root) throws Exception {
        Path dir=root.toRealPath();
        String project=local.portkit.integration.DockerClient.project(dir.toString());
        var docker=mock(local.portkit.integration.DockerClient.class);
        var engine=mock(ServerService.class);
        when(engine.refresh()).thenReturn(json.createArrayNode());
        when(docker.call("volume","ls","-q","--filter","label=com.docker.compose.project="+project)).thenReturn(project+"_postgres");
        var service=new ProvisioningService(engine,docker,json);
        var newer=List.of(new ServerRequest("postgres@17",25432,"env"));
        assertTrue(assertThrows(IllegalStateException.class,()->service.up(dir,newer,null,"")).getMessage().contains("cannot share data"));
        verify(docker,never()).compose(any(),any(),any(),any());
        service.up(dir,List.of(new ServerRequest("postgres",25432,"env")),null,"");
        verify(docker).compose(eq(dir),any(),eq("up"),any());
    }

    @Test void consolePortsAreStableAndLoopback(@TempDir Path dir) throws Exception {
        Path file=dir.resolve("ports.json");
        var ports=new ConsolePorts(json,file);
        int first=ports.port("/demo","mongodb-8081");
        assertTrue(first>=ConsolePorts.BASE && first<ConsolePorts.BASE+ConsolePorts.RANGE);
        assertEquals(first,new ConsolePorts(json,file).port("/demo","mongodb-8081"));
        assertNotEquals(first,ports.port("/demo","mysql-80"));
        assertNotEquals(first,ports.port("/other","mongodb-8081"));
        var requests=List.of(new ServerRequest("mongodb",27017,"env"),new ServerRequest("redis",6379,"env"));
        var compose=json.readTree(Templates.compose(requests,json,null,"",console->ports.port("/demo",console)));
        assertEquals("127.0.0.1:"+first+":8081",compose.at("/services/mongodb-ui/ports/0").asText());
        assertEquals("127.0.0.1:27017:27017",compose.at("/services/mongodb/ports/0").asText());
        assertTrue(compose.at("/services/redis/ports/1").asText().matches("127\\.0\\.0\\.1:1[89][0-9]{3}:5540"));
        try(var other=new java.net.ServerSocket(first,1,java.net.InetAddress.getByName("127.0.0.1"))) {
            ports.release("/demo");
            assertNotEquals(first,ports.port("/demo","mongodb-8081"));
        }
    }

    @Test void prometheusAndGrafanaAreWiredWhenInSameProject() throws Exception {
        var alone=List.of(new ServerRequest("prometheus",9090,"env"));
        var both=List.of(new ServerRequest("grafana",3000,"env"),new ServerRequest("prometheus",9090,"env"));
        assertFalse(json.readTree(Templates.compose(alone,json)).has("configs"));
        assertTrue(json.readTree(Templates.compose(alone,json,null,"127.0.0.1:8081",null)).has("configs"));
        var combined=json.readTree(Templates.compose(both,json,null,"127.0.0.1:8081",null));
        String prom=combined.at("/configs/portkit-prometheus/content").asText();
        assertTrue(prom.contains("host.docker.internal:8081") && prom.contains("/actuator/prometheus"));
        assertTrue(new org.yaml.snakeyaml.Yaml().load(prom) instanceof Map);
        assertEquals("host.docker.internal:host-gateway",combined.at("/services/prometheus/extra_hosts/0").asText());
        assertTrue(combined.at("/configs/portkit-datasource/content").asText().contains("http://prometheus:9090"));
        for(String bad:List.of("http://evil/","127.0.0.1:99999","10.0.0.1:80"))
            assertThrows(IllegalArgumentException.class,()->Templates.compose(both,json,null,bad,null));
    }

    @Test void exportOnlyUsesPublicImages() {
        var requests=new ArrayList<ServerRequest>();
        for(var type:ServiceCatalog.SERVICES) requests.add(new ServerRequest(type.id(),type.port()+20000,"env"));
        String text=Templates.export(requests,json,null,"");
        assertFalse(text.contains("portkit-local/") || text.contains("io.portkit"),text);
        Map<String,Map<String,Map<String,Object>>> config=new org.yaml.snakeyaml.Yaml().load(text);
        assertEquals(List.of("redis:/data"),config.get("services").get("redis").get("volumes"));
        assertEquals("apache/kafka:3.9.1",config.get("services").get("kafka").get("image"));
        assertTrue(text.contains("https://aka.ms/useterms"));
    }

    @Test void frameworkKitsUseDriverSpecificUrls() throws Exception {
        String python=Templates.kit(new ServerRequest("postgres",5433,"sqlalchemy")).get("text").asText();
        assertTrue(python.contains("SQLALCHEMY_DATABASE_URL = \"postgresql+psycopg://app:localdev@127.0.0.1:5433/app\""),python);
        String prisma=Templates.kit(List.of(new ServerRequest("mysql",3307,"prisma"),new ServerRequest("mongodb",27018,"prisma"))).get("text").asText();
        assertTrue(prisma.contains("DATABASE_URL=\"mysql://app:LocalDev42@127.0.0.1:3307/app\"") && prisma.contains("MONGODB_URI="),prisma);
        assertTrue(Templates.kit(new ServerRequest("mysql",3307,"go")).get("text").asText().contains("tcp(127.0.0.1:3307)/app"));
        assertEquals("Host=127.0.0.1;Port=5433;Database=app;Username=app;Password=localdev",
            json.readTree(Templates.kit(new ServerRequest("postgres@17",5433,"dotnet")).get("text").asText()).at("/ConnectionStrings/Default").asText());
    }

    @Test void seedErrorsNameTheLine() {
        assertTrue(SeedService.explain("psql:<stdin>:12: ERROR:  relation \"x\" does not exist").contains("line 12. ERROR:"));
        assertTrue(SeedService.explain("ERROR 1064 (42000) at line 3: You have an error").contains("line 3."));
        assertTrue(SeedService.explain("SyntaxError: /tmp/tmp.1: Unexpected token (4:9)").contains("line 4."));
        assertTrue(SeedService.explain("").contains("rejected"));
    }

    @Test void autoStopChoiceSurvivesRestartAndAllowsLongerDurations(@TempDir Path dir) {
        Path file=dir.resolve("autostop.json");
        var settings=new AutoStopSettings(json,file);
        var row=json.createObjectNode().put("dir","/demo").put("service","mysql").put("volume","mysql-8.0");
        assertEquals(60,settings.minutes(row));
        assertFalse(settings.enabled(row));
        settings.set(row,240);
        var reloaded=new AutoStopSettings(json,file);
        assertTrue(reloaded.enabled(row));
        assertEquals(240,reloaded.minutes(row));
        assertThrows(IllegalArgumentException.class,()->reloaded.set(row,45));
        reloaded.remove(row);
        assertFalse(new AutoStopSettings(json,file).enabled(row));
        assertEquals(28800000,IdleTimer.sample(null,"start",ServerServiceTest.METRICS,5432,0,480).remaining());
        assertEquals(1800000,IdleTimer.sample(null,"start",ServerServiceTest.METRICS,5432,0,30).remaining());
    }
}
