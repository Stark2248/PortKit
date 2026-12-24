package local.portkit.integration;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import java.util.Map;
import java.util.function.Consumer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.core.io.ClassPathResource;

final class ImagePuller {
    static final String REDIS="redis:7-alpine";
    static final String REDIS_BUNDLE="portkit-local/redis-insight:7-rw1";
    static final String INSIGHT="redis/redisinsight@sha256:5a3015f1e220c8e3ffe9c4cab0677e118880a885ca584244fcc8c90a74b0e13f";
    static final String BROKER="apache/kafka:3.9.1";
    static final String BUNDLE="portkit-local/kafka-kafbat:3.9.1-rw1";
    static final String UI="ghcr.io/kafbat/kafka-ui@sha256:c0585fdfed6a9b8adedc3b0965113d4a84f292d61e58a2c7dcc603394defb7d1";
    // Release-time Docker Hub index digests, also verified on the named mirror.
    // MinIO is pinned by digest in its template. Docker cannot tag a mirror copy with that reference.
    // Update these with the Compose templates. Never retry against a mutable mirror tag.
    private static final Map<String,String> MIRRORS=Map.ofEntries(
        Map.entry("gvenzl/oracle-free:23-slim","ghcr.io/gvenzl/oracle-free@sha256:48a3d9db7fa7c2a2fdbdf5fff7502c93e807349a2d625718fe61668cc3daa844"),
        Map.entry("postgres:16-alpine","mirror.gcr.io/library/postgres@sha256:e7642ac3e515e24afb33f63eb6a21f3326e4c0ae6110129f5ef206ee48502c93"),
        Map.entry("postgres:17-alpine","mirror.gcr.io/library/postgres@sha256:84962f84a57fd2e6333de040999ad81cb6497e10bbf428579955fec06c5db325"),
        Map.entry("redis:7-alpine","mirror.gcr.io/library/redis@sha256:7f7d30b7fdd09467bac58198a1f166dd69789d348d4fe859cccb20e0cf287fbe"),
        Map.entry("pgvector/pgvector:pg16","mirror.gcr.io/pgvector/pgvector@sha256:e6d8e5e37ceb25639628e11ca011b90ff6f2b7beb9c2698b2575f3b0038a4c30"),
        Map.entry("apache/kafka:3.9.1","mirror.gcr.io/apache/kafka@sha256:4ceccc577f03f51f6af8dbfda55194d0d892f4fa7913ffbded567ce3895622ed"),
        Map.entry("mongo:8.0","mirror.gcr.io/library/mongo@sha256:409c6c0c62512e19f2b24460e17d5114ed147d555ef4b782d72c902cb816c81c"),
        Map.entry("mongo:7.0","mirror.gcr.io/library/mongo@sha256:2e7d41a1f44c2298ee549ab9be485f1e09fc80864b39d55b2a738d7bd8651208"),
        Map.entry("mongo-express:1.0.2","mirror.gcr.io/library/mongo-express@sha256:1b23d7976f0210dbec74045c209e52fbb26d29b2e873d6c6fa3d3f0ae32c2a64"),
        Map.entry("mysql:8.4","mirror.gcr.io/library/mysql@sha256:2eefa37102820b382a2655dd5f0d3c237dc9e7101881cf8606f0552b134676ac"),
        Map.entry("mysql:8.0","mirror.gcr.io/library/mysql@sha256:7dcddc01f13bab2f15cde676d44d01f61fc9f99fe7785e86196dfc07d358ae2b"),
        Map.entry("phpmyadmin:5-apache","mirror.gcr.io/library/phpmyadmin@sha256:71ef851deb993e6afa458affe78990e7326cd5fdd5fae2d283121a0d5d26fc65"),
        Map.entry("rabbitmq:4-management","mirror.gcr.io/library/rabbitmq@sha256:55a4d0c7057da93a9888eaba861745a673c863b6fd161e2bb01f0de4802c1df5"),
        Map.entry("elasticsearch:8.19.14","mirror.gcr.io/library/elasticsearch@sha256:33a80e56d13fb6773b92f86f87736b4bde158d4b8f26a6c831db578ce39fc526"),
        Map.entry("kibana:8.19.14","mirror.gcr.io/library/kibana@sha256:82d68785303fb6934a0f74b8b50f81d4ba2267a245edd6a311d59413eecd84e8"),
        Map.entry("localstack/localstack:4.14.0","mirror.gcr.io/localstack/localstack@sha256:3ebc37595918b8accb852f8048fef2aff047d465167edd655528065b07bc364a"),
        Map.entry("alpine:3.21","mirror.gcr.io/library/alpine@sha256:bc21487101ae47172509130ee1092cc273a831968d64b617776d1f69c81e42ab"),
        Map.entry("grafana/grafana:12.4.2","mirror.gcr.io/grafana/grafana@sha256:83749231c3835e390a3144e5e940203e42b9589761f20ef3169c716e734ad505"),
        Map.entry("prom/prometheus:v3.10.0","mirror.gcr.io/prom/prometheus@sha256:4a61322ac1103a0e3aea2a61ef1718422a48fa046441f299d71e660a3bc71ae9"),
        Map.entry("axllent/mailpit:v1.29","mirror.gcr.io/axllent/mailpit@sha256:757f22b56c1da03570afdb3d259effe5091018008a81bbedc8158cee7e16fdbc") );

    private final DockerClient docker;
    ImagePuller(DockerClient docker) { this.docker=docker; }

    void ensure(String image,Consumer<PullProgress> progress) {
        if(image.contains("@") ? cached(image) : !docker.call("image","ls","--quiet",image).isBlank()) return;
        if(BUNDLE.equals(image) || REDIS_BUNDLE.equals(image)) {
            boolean redis=REDIS_BUNDLE.equals(image);
            String service=redis?"redis":"kafka";
            String server=redis?REDIS:BROKER;
            ensure(server,progress);
            String ui=redis?ensureInsight(progress):ensureUi(progress);
            progress.accept(PullProgress.stage(redis?"building-redis":"building"));
            try {
                String file=new ClassPathResource("templates/"+service+"/Dockerfile").getContentAsString(StandardCharsets.UTF_8);
                docker.build(file.replace("\r\n","\n").replace("{{brokerImage}}",server).replace("{{uiImage}}",ui),image);
            } catch(IOException e) {
                throw new IllegalStateException("Missing image build instructions for "+service+".");
            } catch(DockerFailure e) {
                throw new IllegalStateException("Could not build the combined "+service+" image. Check Docker BuildKit. "+e.getMessage());
            }
            return;
        }
        String registryName=image.startsWith("quay.io/")?"quay.io":
            image.startsWith("mcr.microsoft.com/")?"mcr.microsoft.com":"Docker Hub";
        try {
            pull(image,new PullProgress.Tracker(image,registryName,"",progress));
        } catch(DockerFailure primary) {
            String alternate=MIRRORS.get(image);
            String why=registryName+" could not download "+image+". "+primary.getMessage();
            if(alternate==null && registryName.equals("Docker Hub") && primary.retryRegistry
                && !primary.getMessage().contains("rate limit")) {
                // Uncatalogued tags have no pinned mirror. Retry once at the original source.
                try {
                    pull(image,new PullProgress.Tracker(image,registryName,primary.getMessage(),progress));
                    return;
                } catch(DockerFailure retry) {
                    throw new IllegalStateException(why+" Docker Hub retry failed. "+retry.getMessage());
                }
            }
            if(!primary.retryRegistry || alternate==null) throw new IllegalStateException(why);
            String registry=alternate.split("/",2)[0];
            try {
                String reason=primary.getMessage().split("[.]",2)[0];
                pull(alternate,new PullProgress.Tracker(image,registry,reason,progress));
            } catch(DockerFailure secondary) {
                throw new IllegalStateException(why+" Retry via "+registry+" failed. "+secondary.getMessage());
            }
            docker.call("tag",alternate,image);
        }
    }

    private boolean cached(String reference) {
        String[] parts=reference.split("@",2);
        String local=docker.call("image","ls","--digests","--format","{{.Digest}}",parts[0]);
        return local.lines().anyMatch(parts[1]::equals);
    }

    private String ensureInsight(Consumer<PullProgress> progress) {
        String mirror="mirror.gcr.io/"+INSIGHT;
        if(cached(INSIGHT)) return INSIGHT;
        if(cached(mirror)) return mirror;
        try {
            pull(INSIGHT,new PullProgress.Tracker("RedisInsight","Docker Hub","",progress));
            return INSIGHT;
        } catch(DockerFailure primary) {
            String why="RedisInsight download from Docker Hub failed. "+primary.getMessage();
            if(!primary.retryRegistry) throw new IllegalStateException(why);
            try {
                pull(mirror,new PullProgress.Tracker("RedisInsight","mirror.gcr.io",primary.getMessage().split("[.]",2)[0],progress));
                return mirror;
            } catch(DockerFailure secondary) {
                throw new IllegalStateException(why+" Retry via mirror.gcr.io failed. "+secondary.getMessage());
            }
        }
    }

    String ensureUi(Consumer<PullProgress> progress) {
        if(cached(UI)) return UI;
        try {
            pull(UI,new PullProgress.Tracker("Kafbat UI","ghcr.io","",progress));
            return UI;
        } catch(DockerFailure e) {
            throw new IllegalStateException("Kafbat UI download from ghcr.io failed. "+e.getMessage());
        }
    }

    private void pull(String reference,PullProgress.Tracker tracker) {
        var config=JsonNodeFactory.instance.objectNode();
        config.putObject("services").putObject("image").put("image",reference);
        try {
            docker.stream(config.toString(),tracker,"compose","--progress","json","-p","portkit-pull","-f","-","pull","image");
        } catch(DockerFailure e) {
            if(!e.unsupportedProgress) throw e;
            docker.stream("",tracker,"pull",reference);
        }
    }
}
