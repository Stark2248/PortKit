package local.portkit.integration;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class DockerClientTest {
    @Test void supportsNativeLinuxContainersOnBothArchitectures() {
        DockerClient.validatePlatform("linux/amd64");
        DockerClient.validatePlatform("linux/arm64");
        assertThrows(IllegalStateException.class,()->DockerClient.validatePlatform("windows/amd64"));
    }
}
