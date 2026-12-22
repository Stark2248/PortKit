package local.portkit.integration;

import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImagePullerTest {
    static final String ORACLE="gvenzl/oracle-free:23-slim";
    static class FakeDocker extends DockerClient {
        String cache="",failure="Get https://example.invalid/?Signature=private: EOF",secondary="";
        final List<String> pulls=new ArrayList<>(), tags=new ArrayList<>();
        String built;
        @Override void build(String file,String image) {
            if(ImagePuller.REDIS_BUNDLE.equals(image)) {
                assertTrue(file.contains("FROM "+ImagePuller.REDIS+" AS redis"));
                assertTrue(file.contains(ImagePuller.INSIGHT));
                assertFalse(file.contains("{{"));
                built=image;
                return;
            }
            assertTrue(file.contains("FROM "+ImagePuller.BROKER));
            assertTrue(file.contains("FROM "+ImagePuller.UI));
            assertTrue(file.contains("KAFKA_CLUSTERS_0_READONLY=false"));
            built=image;
        }
        @Override public String call(String... args) {
            if(args[0].equals("tag")) tags.addAll(List.of(args));
            return cache;
        }
        @Override void stream(String input, Consumer<String> listener,String... args) {
            pulls.add(input);
            String error=pulls.size()==1?failure:secondary;
            if(!error.isEmpty()) throw DockerFailure.from(error,"pull");
        }
    }

    @Test void customTagRetriesOnlyOnOriginalRegistryAfterInterruption() {
        var docker=new FakeDocker();
        new ImagePuller(docker).ensure("nginx:alpine",event->{});
        assertEquals(2,docker.pulls.size());
        assertEquals(docker.pulls.getFirst(),docker.pulls.getLast());
        assertTrue(docker.tags.isEmpty());
    }

    @Test void retriesUsingOnlyPinnedMirrorAndRestoresExpectedTag() {
        for(String image:List.of(ORACLE,"postgres:16-alpine","pgvector/pgvector:pg16","apache/kafka:3.9.1","redis:7-alpine")) {
            var docker=new FakeDocker();
            var events=new ArrayList<PullProgress>();
            new ImagePuller(docker).ensure(image,events::add);
            assertEquals(2,docker.pulls.size());
            String ref=docker.tags.get(1);
            assertTrue(ref.matches("(ghcr.io|mirror.gcr.io)/.+@sha256:[a-f0-9]{64}"));
            assertTrue(docker.pulls.getLast().contains(ref));
            assertEquals(image,docker.tags.getLast());
            assertFalse(events.getLast().retryReason().contains("private"));
            assertEquals(image.equals(ORACLE)?"ghcr.io":"mirror.gcr.io",events.getLast().registry());
        }
    }

    @Test void kafkaBuildsOneImageAfterBothPulls() {
        var docker=new FakeDocker();
        docker.failure="";
        var events=new ArrayList<PullProgress>();
        new ImagePuller(docker).ensure(ImagePuller.BUNDLE,events::add);
        assertEquals(2,docker.pulls.size());
        assertTrue(docker.pulls.getFirst().contains(ImagePuller.BROKER));
        assertTrue(docker.pulls.getLast().contains(ImagePuller.UI));
        assertEquals("ghcr.io",events.get(1).registry());
        assertEquals("building",events.getLast().stage());
        assertEquals(ImagePuller.BUNDLE,docker.built);
    }

    @Test void redisInsightUsesPinnedFallbackAndBuildsOnce() {
        var docker=new FakeDocker();
        docker.failure="";
        docker.secondary="unexpected EOF";
        var events=new ArrayList<PullProgress>();
        new ImagePuller(docker).ensure(ImagePuller.REDIS_BUNDLE,event->{
            events.add(event);
            if(event.registry().equals("mirror.gcr.io")) docker.secondary="";
        });
        assertEquals(3,docker.pulls.size());
        assertTrue(docker.pulls.getFirst().contains(ImagePuller.REDIS));
        assertTrue(docker.pulls.getLast().contains("mirror.gcr.io/"+ImagePuller.INSIGHT));
        assertEquals("building-redis",events.getLast().stage());
        assertEquals(ImagePuller.REDIS_BUNDLE,docker.built);
    }

    @Test void localCacheSkipsDownloads() {
        var docker=new FakeDocker();
        docker.cache="id";
        new ImagePuller(docker).ensure(ORACLE,p->fail());
        assertTrue(docker.pulls.isEmpty());
    }

    @Test void localOrSecurityFailuresDoNotRetry() {
        for(String message:List.of("no space left on device","unauthorized","x509: certificate expired","permission denied")) {
            var docker=new FakeDocker();
            docker.failure=message;
            assertThrows(IllegalStateException.class,()->new ImagePuller(docker).ensure(ORACLE,p->{}));
            assertEquals(1,docker.pulls.size());
        }
    }

    @Test void bothCausesAreSafeAndVisible() {
        var docker=new FakeDocker();
        docker.secondary="no space left on device";
        String error=assertThrows(IllegalStateException.class,()->new ImagePuller(docker).ensure(ORACLE,p->{})).getMessage();
        assertTrue(error.contains("interrupted") && error.contains("ghcr.io") && error.contains("storage"));
        assertFalse(error.contains("private"));
        assertTrue(docker.tags.isEmpty());
    }

    @Test void concurrentLayersCountBytesOnceAndNeverTreatExtractionSecondsAsBytes() {
        var events=new ArrayList<PullProgress>();
        var tracker=new PullProgress.Tracker(ORACLE,"Docker Hub","",events::add);
        tracker.accept("{\"id\":\"abcdef123456\",\"text\":\"Pulling fs layer\"}");
        tracker.accept("{\"id\":\"f55179448640\",\"text\":\"Downloading\",\"current\":30,\"total\":100}");
        assertEquals(0,events.getLast().total());
        tracker.accept("{\"id\":\"abcdef123456\",\"text\":\"Already exists\"}");
        assertEquals(100,events.getLast().total());
        assertEquals(30,events.getLast().bytes());
        tracker.accept("{\"id\":\"f55179448640\",\"text\":\"Extracting\",\"current\":1}");
        assertEquals(100,events.getLast().bytes());
        assertEquals(2,events.getLast().downloaded());
        assertEquals(1,events.getLast().extracted());
        tracker.accept("f55179448640: Pull complete");
        assertEquals(2,events.getLast().extracted());
    }
}
