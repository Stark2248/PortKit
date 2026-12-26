package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.*;
import local.portkit.integration.DockerMetrics;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

@Service
public class ResourceMonitor {
    public record Point(long time,Double cpu,Double memory,Double disk,long diskTime,boolean running) {}
    public record Overview(Map<String,Point> current,Map<String,ResourceAlerts.Settings> settings,
        List<ResourceAlerts.Event> active,List<ResourceAlerts.Event> events,String error) {}
    private final ServerService servers;
    private final DockerMetrics docker;
    private final ResourceAlerts alerts;
    private final UsageStore usageStore;
    private final Map<String,Deque<Point>> history=new HashMap<>();
    private final Map<String,Point> current=new HashMap<>();
    private final ScheduledExecutorService workers=Executors.newScheduledThreadPool(2,
        Thread.ofPlatform().name("resource-monitor-",0).daemon().factory());
    private volatile DockerMetrics.Storage storage;
    private volatile boolean scanning;
    private volatile long lastScan;
    private Set<String> lastIds=Set.of();
    private String error;

    @Autowired ResourceMonitor(ServerService servers,DockerMetrics docker,ObjectMapper json) {
        this(servers,docker,new ResourceAlerts(json,Path.of("resource-alerts.json")),
            new UsageStore(Path.of(System.getProperty("portkit.data","."),"usage-history")));
    }

    ResourceMonitor(ServerService servers,DockerMetrics docker,ResourceAlerts alerts,UsageStore usageStore) {
        this.usageStore=usageStore;
        this.servers=servers;
        this.docker=docker;
        this.alerts=alerts;
    }

    @PostConstruct void start() {
        workers.scheduleAtFixedRate(this::sample,0,10,TimeUnit.SECONDS);
    }

    @PreDestroy void stop() { workers.shutdownNow(); }

    private static Set<String> members(ObjectNode row,boolean runningOnly) {
        var ids=new HashSet<String>();
        if(!runningOnly || "running".equals(row.path("state").asText())) ids.add(row.get("id").asText());
        if(row.has("companionId") && (!runningOnly || row.path("companionRunning").asBoolean()))
            ids.add(row.get("companionId").asText());
        return ids;
    }

    // Disk inspection can be expensive. Keep it off both the stats and inventory threads.
    void sample() {
        try {
            var rows=servers.resourceInventory();
            var ids=new HashSet<String>();
            var running=new HashSet<String>();
            for(var row:rows.values()) {
                ids.addAll(members(row,false));
                running.addAll(members(row,true));
            }
            if(!scanning && !ids.isEmpty() && (!ids.equals(lastIds) || System.currentTimeMillis()-lastScan>=300000)) {
                scanning=true;
                lastIds=ids;
                workers.execute(()->{
                    try { storage=docker.storage(ids); }
                    catch(Exception e) { storage=null; }
                    finally { lastScan=System.currentTimeMillis(); scanning=false; }
                });
            }
            var stats=docker.stats(running);
            accept(rows,stats,storage,System.currentTimeMillis());
        } catch(Exception e) {
            synchronized(this) {
                error="Resource readings unavailable. Check Docker. PortKit will retry automatically.";
                alerts.interruptSamples();
                current.clear();
            }
        }
    }

    synchronized void accept(Map<String,ObjectNode> rows,Map<String,DockerMetrics.Usage> stats,
                             DockerMetrics.Storage disk,long now) {
        current.clear();
        var all=new HashSet<String>();
        var running=new HashSet<String>();
        for(var entry:rows.entrySet()) {
            var row=entry.getValue();
            var ids=members(row,false);
            var live=members(row,true);
            all.addAll(ids);
            running.addAll(live);
            String label=row.path("image").asText(row.path("service").asText())+" · "+row.path("port").asText();
            record(entry.getKey(),label,ids,live,stats,disk,now,"running".equals(row.path("state").asText()));
        }
        record("all","All servers",all,running,stats,disk,now,!running.isEmpty());
        history.keySet().retainAll(current.keySet());
        for(String id:List.copyOf(alerts.settings.keySet())) {
            if(!current.containsKey(id)) alerts.forget(id,now);
        }
        error=stats.keySet().containsAll(running)?null:"Some readings are missing. Combined CPU and memory are paused.";
        String issue=alerts.save();
        if(issue!=null) error=issue;
        if(!usageStore.append(current,now))
            error=(error==null?"":error+" ")+"Cannot maintain local usage history. Check disk space and permissions.";
    }

    public ServiceUsage usage(String id,int minutes) {
        return usageStore.read(id,minutes,System.currentTimeMillis());
    }

    private void record(String id,String label,Set<String> ids,Set<String> live,Map<String,DockerMetrics.Usage> stats,
                        DockerMetrics.Storage storage,long now,boolean running) {
        boolean complete=stats.keySet().containsAll(live);
        double cpu=0,mem=0;
        if(complete) for(String member:live) {
            var usage=stats.get(member);
            cpu+=usage.cpu();
            mem+=usage.memory();
        }
        boolean report=complete && (!live.isEmpty() || id.equals("all"));
        Double disk=storage!=null && now-storage.time()<380000 ? storage.total(ids) : null;
        var point=new Point(now,report?cpu:null,report?mem:null,disk,disk==null?0:storage.time(),running);
        current.put(id,point);
        var series=history.computeIfAbsent(id,k->new ArrayDeque<>());
        var last=series.peekLast();
        series.addLast(point);
        while(series.size()>8641 || series.getFirst().time()<now-86400000) series.removeFirst();
        alerts.observe(id,label,"cpu",point.cpu(),now);
        alerts.observe(id,label,"memory",point.memory(),now);
        if(live.isEmpty() && !id.equals("all")) alerts.clearRuntime(id,now);
        if(last==null || point.diskTime()!=last.diskTime()) alerts.observe(id,label,"disk",disk,point.diskTime());
    }

    public synchronized Overview overview() {
        return new Overview(Map.copyOf(current),Map.copyOf(alerts.settings),List.copyOf(alerts.active.values()),
            List.copyOf(alerts.events),error);
    }

    public synchronized List<Point> history(String id,int minutes) {
        if(!Set.of(5,15,60,1440).contains(minutes)) throw new IllegalArgumentException("Unknown time range.");
        var series=history.get(id);
        if(series==null) return List.of();
        long cutoff=System.currentTimeMillis()-minutes*60000L;
        return series.stream().filter(p->p.time()>=cutoff).toList();
    }

    public synchronized Overview configure(String id,ResourceAlerts.Settings config) {
        if(!"all".equals(id) && !current.containsKey(id))
            throw new IllegalArgumentException("Wait for the next sample or refresh the server list.");
        alerts.configure(id,config,System.currentTimeMillis());
        if(config.limits().containsKey("disk")) lastScan=0;
        return overview();
    }
}
