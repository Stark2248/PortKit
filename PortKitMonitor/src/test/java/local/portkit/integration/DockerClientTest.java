package local.portkit.integration;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DockerClientTest {
    @Test void supportsNativeLinuxContainersOnBothArchitectures() {
        DockerClient.validatePlatform("linux/amd64");
        DockerClient.validatePlatform("linux/arm64");
        assertThrows(IllegalStateException.class,()->DockerClient.validatePlatform("windows/amd64"));
    }

    @Test void stopTimeoutExceedsEveryGracePeriod() throws Exception {
        assertEquals(90,DockerClient.timeout("stop"));
        assertEquals(90,DockerClient.timeout("restart"));
        assertEquals(90,DockerClient.timeout("start"));
        assertEquals(30,DockerClient.timeout("ps"));
        var base=java.nio.file.Path.of("src/main/resources/templates");
        for(var service:java.util.List.of("postgres","pgvector","oracle","mysql","mongodb","elasticsearch","sqlserver","kafka","redis")) {
            var config=new com.fasterxml.jackson.databind.ObjectMapper()
                .readTree(base.resolve(service).resolve("compose.json").toFile());
            String grace=config.at("/services/"+service+"/stop_grace_period").asText();
            assertTrue(grace.matches("[0-9]+s"),"Missing grace period for "+service);
            assertTrue(Integer.parseInt(grace.substring(0,grace.length()-1))<90,"Grace period must fit the stop timeout: "+service);
        }
    }
}
