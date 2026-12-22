package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.integration.DockerClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ImageSearchTest {
    @Test void rejectsUrlsFlagsAndOtherRegistries() throws Exception {
        var docker=mock(DockerClient.class);
        var search=new ImageSearchService(docker,new ObjectMapper());
        for(String query:new String[]{"","--help","a b","https://example.com/x","localhost/nginx",
            "registry.example/name","localhost:5000/name","redis:7","../redis","a/b/c","a".repeat(129)})
            assertThrows(IllegalArgumentException.class,()->search.search(query,false),query);
        verifyNoInteractions(docker);
    }

    @Test void matchesOnlyExactRepositoriesAndSanitizesResults() throws Exception {
        var docker=mock(DockerClient.class);
        var search=new ImageSearchService(docker,new ObjectMapper());
        when(docker.call("search","--limit","15","--format","{{json .}}","redis")).thenReturn("""
            {"Name":"redis","IsOfficial":"true","StarCount":"456"}
            {"Name":"other/redis","IsOfficial":"false","Description":"Text"}
            {"Name":"../../unsafe"}
            """);
        var results=search.search(" docker.io/library/Redis ",false);
        assertEquals(2,results.size());
        assertEquals("redis",results.getFirst().service());
        assertTrue(results.getFirst().official());
        assertEquals(456,results.getFirst().stars());
        assertEquals("https://hub.docker.com/_/redis",results.getFirst().url());
        assertEquals("https://hub.docker.com/r/other/redis",results.getLast().url());
        assertNull(results.getLast().service());
        when(docker.call("search","--limit","15","--format","{{json .}}","--filter","is-official=true","redis"))
            .thenReturn("{\"Name\":\"other/redis\",\"IsOfficial\":\"false\"}");
        assertTrue(search.search("redis",true).isEmpty());
    }

    @Test @EnabledIfSystemProperty(named="search.docker.test",matches="true")
    void liveHub() throws Exception {
        var search=new ImageSearchService(new DockerClient(),new ObjectMapper());
        assertTrue(search.search("postgres",true).stream().anyMatch(m->m.official() && "postgres".equals(m.service())));
        assertTrue(search.search("grafana/grafana",false).stream().anyMatch(m->"grafana".equals(m.service())));
    }
}
