package local.portkit.service;

import local.portkit.model.ServiceType;
import local.portkit.model.DropRequest;
import local.portkit.integration.DockerClient;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.fasterxml.jackson.core.JsonProcessingException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import java.nio.file.Path;
import java.util.*;

@Service
public class ServerService {
    private final ObjectMapper json;
    private final DockerClient docker;
    private final Map<String,IdleTimer> timers=new HashMap<>();
    Path projectsRoot=ProjectFolders.ROOT;
    private final AutoStopSettings autoStop;
    private final Set<String> held=new HashSet<>();
    private volatile ArrayNode snapshot;

    @Autowired ServerService(ObjectMapper json,DockerClient docker,AutoStopSettings autoStop) {
        this.json=json;
        this.docker=docker;
        this.autoStop=autoStop;
    }
    ServerService(ObjectMapper json,DockerClient docker) {
        this(json,docker,new AutoStopSettings(json,null));
    }

    /** Keeps a stopped server stopped while its volume is copied or replaced. */
    synchronized void hold(String id) {
        if(!held.add(id)) throw new IllegalStateException("PortKit is still working on this server's data. Try again shortly.");
    }
    synchronized void release(String id) { held.remove(id); }
    synchronized void requireFree(String id) {
        if(held.contains(id)) throw new IllegalStateException("PortKit is still working on this server's data. Try again shortly.");
    }

    private static int internalPort(String service) {
        String base=ServiceCatalog.base(service);
        return ServiceCatalog.SERVICES.stream().filter(s->s.id().equals(base))
            .mapToInt(ServiceType::port).findFirst().orElse(0);
    }

    ObjectNode identify(JsonNode container) {
        var labels=container.path("Config").path("Labels");
        String dir=labels.path("com.docker.compose.project.working_dir").asText();
        String service=labels.path("com.docker.compose.service").asText();
        String id=container.path("Id").asText();
        boolean custom="custom".equals(service);
        int port=custom?CustomImage.identify(container,labels):internalPort(service);
        if(dir.isBlank() || port==0 || !id.matches("[0-9a-f]{64}") ||
           !DockerClient.project(dir).equals(labels.path("com.docker.compose.project").asText()) ||
           !"False".equals(labels.path("com.docker.compose.oneoff").asText())) return null;
        // Older PortKit versions used Compose stdin without the managed label.
        if(!"true".equals(labels.path("io.portkit.managed").asText()) &&
           !"-".equals(labels.path("com.docker.compose.project.config_files").asText())) return null;
        var binding=container.path("HostConfig").path("PortBindings").path(port+"/tcp").path(0);
        if(!"127.0.0.1".equals(binding.path("HostIp").asText())) return null;
        var state=container.path("State");
        var row=json.createObjectNode().put("id",id).put("dir",dir)
            .put("kafkaUiBundled","kafka".equals(service) && labels.path("io.portkit.kafka-ui-bundled").asBoolean())
            .put("project",dir.substring(1+Math.max(dir.lastIndexOf('/'),dir.lastIndexOf('\\'))))
            .put("service",service).put("port",binding.path("HostPort").asText())
            .put("state",state.path("Status").asText()).put("started",state.path("StartedAt").asText())
            .put("health",state.path("Health").path("Status").asText());
        row.put("projectId",DockerClient.project(dir));
        String volume=custom?CustomImage.volume(labels):labels.path("io.portkit.volume").asText();
        String version=custom?"":labels.path("io.portkit.service-version").asText();
        if(!volume.isEmpty()) row.put("volume",volume);
        if(!version.isEmpty()) row.put("version",version);
        if(custom) {
            row.put("image",container.at("/Config/Image").asText()).put("containerPort",port)
                .put("project","Custom · TCP "+port);
        }
        if("redis".equals(service) && labels.path("io.portkit.redis-insight").asBoolean()) {
            row.put("redisInsightBundled",true);
            var ui=container.at("/NetworkSettings/Ports/5540~1tcp/0");
            int uiPort=ui.path("HostPort").asInt();
            if("127.0.0.1".equals(ui.path("HostIp").asText()) && uiPort>0 && uiPort<=65535
                && "running".equals(row.path("state").asText()) && "healthy".equals(row.path("health").asText()))
                row.put("redisInsightUrl","http://127.0.0.1:"+uiPort+"/");
        }
        return row;
    }

    Map<String,ObjectNode> list() {
        var rows=new LinkedHashMap<String,ObjectNode>();
        String ids=docker.call("ps","-aq","--no-trunc","--filter","label=com.docker.compose.project","--filter","name=portkit-");
        if(ids.isBlank()) return rows;
        var args=new ArrayList<>(List.of("inspect","--type","container"));
        args.addAll(List.of(ids.split("\\s+")));
        try {
            var containers=json.readTree(docker.call(args.toArray(String[]::new)));
            if(!containers.isArray()) throw new IllegalStateException("Missing Docker inventory");
            for(var container:containers) {
                var row=identify(container);
                if(row!=null) {
                    if("minio".equals(row.path("service").asText()) && "running".equals(row.path("state").asText()))
                        row.put("health",minioHealth(row));
                    ServerConsoles.attach(row,containers);
                    rows.put(row.get("id").asText(),row);
                }
            }
            return rows;
        } catch(JsonProcessingException e) { throw new IllegalStateException("Invalid Docker inventory.",e); }
    }

    long now() { return System.currentTimeMillis(); }

    Map<String,ObjectNode> resourceInventory() {
        var rows=list();
        for(var row:rows.values()) {
            if("kafka".equals(row.path("service").asText()) && !row.path("kafkaUiBundled").asBoolean()) {
                String ui=KafkaUiService.find(docker,row.get("id").asText());
                if(!ui.isEmpty()) row.put("companionId",ui).put("companionRunning",true);
            }
        }
        return rows;
    }

    private IdleTimer check(ObjectNode row,IdleTimer last,int minutes) {
        if(row==null || !"running".equals(row.path("state").asText()) ||
            !"healthy".equals(row.path("health").asText())) return null;
        String metrics=docker.call("exec",row.get("id").asText(),"cat","/proc/net/dev","/proc/net/tcp","/proc/net/tcp6");
        return IdleTimer.sample(last,row.get("started").asText(),metrics,
            internalPort(row.get("service").asText()),now(),minutes);
    }

    private void updateTimer(String id,ObjectNode row) {
        if(row==null || "exited".equals(row.path("state").asText()) || "created".equals(row.path("state").asText())) {
            timers.remove(id);
            return;
        }
        int minutes=autoStop.minutes(row);
        row.put("enabled",true).put("duration",minutes);
        if(!"running".equals(row.path("state").asText())) return;
        try {
            IdleTimer next=check(row,timers.get(id),minutes);
            if(next!=null && next.remaining()==0) {
                next=check(list().get(id),next,minutes);
                if(next!=null && next.remaining()==0) {
                    ServerConsoles.stop(docker,row);
                    docker.call("stop",id);
                    timers.remove(id);
                    row.put("enabled",false).put("state","exited");
                    row.remove("consoleUrl");
                    return;
                }
            }
            timers.put(id,next);
            if(next!=null) row.put("busy",next.busy()).put("remaining",next.remaining());
        } catch(IllegalStateException e) {
            timers.put(id,null);
            row.put("warning","Check failed · timer reset");
        }
    }

    @Scheduled(fixedDelay=15000)
    void poll() {
        try { refresh(); } catch(IllegalStateException ignored) { /* API retries when snapshot is missing */ }
    }

    boolean minioReady(int port) { return MinioHealth.ready(port); }

    private String minioHealth(ObjectNode row) {
        if(minioReady(row.get("port").asInt())) return "healthy";
        try {
            long age=now()-java.time.Instant.parse(row.path("started").asText()).toEpochMilli();
            if(age>=0 && age<90000) return "starting";
        } catch(java.time.format.DateTimeParseException ignored) { /* An unknown start time is not a grace period. */ }
        return "unhealthy";
    }

    public synchronized ArrayNode refresh() {
        try {
            var rows=list();
            var ids=new LinkedHashSet<>(timers.keySet());
            for(var row:rows.values()) if(autoStop.enabled(row)) ids.add(row.get("id").asText());
            for(String id:ids) updateTimer(id,rows.get(id));
            return snapshot=json.createArrayNode().addAll(rows.values());
        } catch(IllegalStateException e) {
            timers.replaceAll((id,timer)->null);
            snapshot=null;
            throw e;
        }
    }

    public JsonNode rows() {
        var current=snapshot;
        return current==null ? refresh() : current;
    }

    String verifiedVolume(ObjectNode row) {
        String project=DockerClient.project(row.get("dir").asText());
        String volumePart=ServiceCatalog.volumePart(row);
        String volume=project+"_"+volumePart;
        try {
            var mounts=json.readTree(docker.call("inspect","--type","container","--format","{{json .Mounts}}",row.get("id").asText()));
            var labels=json.readTree(docker.call("volume","inspect","--format","{{json .Labels}}",volume));
            for(var mount:mounts) {
                if("volume".equals(mount.path("Type").asText()) && volume.equals(mount.path("Name").asText())
                    && project.equals(labels.path("com.docker.compose.project").asText())
                    && volumePart.equals(labels.path("com.docker.compose.volume").asText())) return volume;
            }
        } catch(JsonProcessingException | IllegalStateException ignored) {
            // A failed inspection must leave the server and its data untouched.
        }
        throw new IllegalStateException("Cannot verify this server's data volume. Nothing was removed.");
    }

    public synchronized JsonNode drop(String id, DropRequest request) {
        if(!request.confirmed() || !id.matches("[a-f0-9]{64}"))
            throw new IllegalArgumentException("Confirm the server before dropping it.");
        String port=request.port();
        boolean deleteData=request.deleteData();
        String typedPort=request.typedPort();
        var row=list().get(id);
        if(row==null || !row.get("port").asText().equals(port))
            throw new IllegalArgumentException("Server changed or no longer exists. Refresh and try again.");
        if(deleteData && !port.equals(typedPort))
            throw new IllegalArgumentException("Type the server port to confirm permanent data deletion.");
        boolean custom="custom".equals(row.path("service").asText());
        if(custom && deleteData && row.path("volume").asText().isEmpty())
            throw new IllegalArgumentException("Custom images have no PortKit-managed data volume.");
        requireFree(id);
        String volume=deleteData ? verifiedVolume(row) : null;
        ServerConsoles.stop(docker,row);
        timers.remove(id);
        autoStop.remove(row);
        snapshot=null;
        if("running".equals(row.path("state").asText())) docker.call("stop",id);
        if(row.has("companionId")) docker.call("rm",row.get("companionId").asText());
        docker.call("rm",id);
        if(custom) removeCustomNetwork(row);
        if(volume!=null) {
            try { docker.call("volume","rm",volume); }
            catch(IllegalStateException ex) {
                throw new IllegalStateException("Server removed. Docker could not confirm deletion of volume "+volume+". Check the Docker engine.");
            }
            // Free the host port for automatic allocation now that the volume is gone.
            if(!custom) ProjectFolders.cleanup(projectsRoot,Path.of(row.get("dir").asText()),json,spec(row),port);
        }
        return refresh();
    }

    /** The name used in portkit.json, such as postgres or postgres@17. */
    static String spec(JsonNode row) {
        String version=row.path("version").asText();
        return row.path("service").asText()+(version.isEmpty()?"":"@"+version);
    }

    private void removeCustomNetwork(ObjectNode row) {
        String project=DockerClient.project(row.path("dir").asText());
        try {
            var network=json.readTree(docker.call("network","inspect",project+"_default")).path(0);
            var labels=network.path("Labels");
            String id=network.path("Id").asText();
            if(id.matches("[0-9a-f]{64}") && network.path("Containers").isEmpty()
                && "true".equals(labels.path("io.portkit.custom").asText())
                && project.equals(labels.path("com.docker.compose.project").asText()))
                docker.call("network","rm",id);
        } catch(JsonProcessingException | IllegalStateException ignored) { /* Never remove an unverified network. */ }
    }

    public synchronized JsonNode autoStop(String id,Integer minutes) {
        if(!id.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Invalid service id.");
        var row=list().get(id);
        if(row==null) throw new IllegalArgumentException("Service no longer available.");
        if(row.has("image")) throw new IllegalArgumentException("Auto-stop requires a supported service with network metrics.");
        if(minutes==null || minutes==0) {
            timers.remove(id);
            autoStop.remove(row);
        } else {
            if(!AutoStopSettings.ALLOWED.contains(minutes))
                throw new IllegalArgumentException("Choose 30 minutes, 1, 4 or 8 hours.");
            if(!"running".equals(row.path("state").asText()))
                throw new IllegalArgumentException("Start the server before enabling auto-stop.");
            autoStop.set(row,minutes);
            // Begin a full new interval from the current network counters.
            timers.put(id,null);
        }
        return refresh();
    }

    public synchronized JsonNode action(String id,String op) {
        if(!id.matches("[a-f0-9]{64}") || !op.matches("start|stop|restart|enable|disable"))
            throw new IllegalArgumentException("Invalid service action.");
        var row=list().get(id);
        if(row==null) throw new IllegalArgumentException("Service no longer available.");
        requireFree(id);
        var state=row.get("state").asText();
        if(op.equals("enable") && row.has("image"))
            throw new IllegalArgumentException("Auto-stop requires a supported service with network metrics.");
        if(op.equals("disable")) { timers.remove(id); autoStop.remove(row); }
        else if(op.equals("enable") && state.equals("running")) { autoStop.set(row,60); timers.put(id,null); }
        else if(op.equals("restart") && state.equals("running")) {
            if(row.has("companionId")) ServerConsoles.stop(docker,row);
            docker.call("restart",id);
            ServerConsoles.start(docker,row);
            // Keep the opt-in, but begin a fresh idle interval once the server is healthy.
            if(timers.containsKey(id)) timers.put(id,null);
        }
        else if((op.equals("stop") && (state.equals("running") || state.equals("restarting")))
            || (op.equals("start") && (state.equals("exited") || state.equals("created")))) {
            if(op.equals("stop")) ServerConsoles.stop(docker,row);
            timers.remove(id);
            docker.call(op,id);
            if(op.equals("start")) ServerConsoles.start(docker,row);
        } else throw new IllegalArgumentException("Invalid action for this service state.");
        return refresh();
    }
}
