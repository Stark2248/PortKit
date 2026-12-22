package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public final class ResourceAlerts {
    public record Limits(Double warning,Double critical) {
        void validate() {
            for(Double n:new Double[]{warning,critical})
                if(n!=null && (!Double.isFinite(n) || n<=0 || n>1e12))
                    throw new IllegalArgumentException("Thresholds must be positive numbers.");
            if(warning!=null && critical!=null && warning>=critical)
                throw new IllegalArgumentException("Warning must be lower than critical.");
        }
    }
    public record Settings(int seconds,Map<String,Limits> limits) {
        void validate(String id) {
            if(limits==null || !Set.of(0,30,60,300).contains(seconds))
                throw new IllegalArgumentException("Select a supported alert delay.");
            var allowed=id.equals("all")?Set.of("memory"):Set.of("cpu","memory","disk");
            limits.forEach((metric,level)->{
                if(!allowed.contains(metric) || level==null) throw new IllegalArgumentException("Unknown resource.");
                level.validate();
            });
        }
    }
    public record Event(long time,String id,String label,String metric,String level,Double value,Double threshold) {}
    record Stored(Map<String,Settings> settings,Map<String,Event> active,List<Event> events) {}
    private static final class Pending {
        long warning=-1,critical=-1,last=-1;
    }
    private final Map<String,Pending> pending=new HashMap<>();
    final Map<String,Settings> settings=new HashMap<>();
    final Map<String,Event> active=new LinkedHashMap<>();
    final List<Event> events=new ArrayList<>();
    private final ObjectMapper json;
    private final Path file;
    private boolean dirty,unreadable;

    ResourceAlerts(ObjectMapper json,Path file) {
        this.json=json;
        this.file=file;
        if(!Files.exists(file)) return;
        try {
            var saved=json.readValue(Files.readAllBytes(file),Stored.class);
            saved.settings.forEach((id,s)->s.validate(id));
            settings.putAll(saved.settings);
            active.putAll(saved.active);
            events.addAll(saved.events);
        } catch(IOException|RuntimeException ex) {
            unreadable=true;
            settings.clear();
            active.clear();
            events.clear();
        }
    }

    String save() {
        if(unreadable) return "Cannot read resource-alerts.json. Check the file and restart the monitor.";
        if(!dirty) return null;
        Path temp=null;
        try {
            temp=Files.createTempFile(file.toAbsolutePath().getParent(),"alerts-",".tmp");
            Files.write(temp,json.writeValueAsBytes(new Stored(settings,active,events)));
            try { Files.move(temp,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
            catch(AtomicMoveNotSupportedException e) { Files.move(temp,file,StandardCopyOption.REPLACE_EXISTING); }
            dirty=false;
            return null;
        } catch(IOException e) {
            return "Alert changes are in memory only. Check write access to the monitor data folder.";
        } finally {
            if(temp!=null) try { Files.deleteIfExists(temp); } catch(IOException ignored) {}
        }
    }

    void configure(String id,Settings config,long now) {
        config.validate(id);
        if(unreadable) throw new IllegalStateException(save());
        if(config.equals(settings.get(id))) return;
        clear(id,"reset",now);
        settings.put(id,config);
        dirty=true;
        String error=save();
        if(error!=null) throw new IllegalStateException(error);
    }

    void interruptSamples() { pending.clear(); }

    void forget(String id,long now) {
        clear(id,"removed",now);
        settings.remove(id);
        dirty=true;
    }

    void clearRuntime(String id,long now) {
        for(String metric:List.of("cpu","memory")) {
            var event=active.get(id+"/"+metric);
            if(event!=null) change(new Event(now,id,event.label,metric,"stopped",null,event.threshold));
        }
    }

    void clear(String id,String reason,long now) {
        pending.keySet().removeIf(k->k.startsWith(id+"/"));
        for(var event:List.copyOf(active.values()))
            if(event.id.equals(id)) change(new Event(now,id,event.label,event.metric,reason,null,event.threshold));
    }

    private void change(Event event) {
        String key=event.id+"/"+event.metric;
        if(event.level.equals("critical") || event.level.equals("warning")) active.put(key,event);
        else active.remove(key);
        events.add(0,event);
        if(events.size()>200) events.removeLast();
        dirty=true;
    }

    void observe(String id,String label,String metric,Double value,long now) {
        var config=settings.get(id);
        if(config==null) return;
        var rule=config.limits.get(metric);
        if(rule==null || rule.warning==null && rule.critical==null) return;
        String key=id+"/"+metric;
        if(value==null) { pending.remove(key); return; }
        var p=pending.computeIfAbsent(key,k->new Pending());
        if(now-p.last>(metric.equals("disk")?390000:25000) || now<p.last) {
            p.warning=-1;
            p.critical=-1;
        }
        p.last=now;
        p.warning=since(rule.warning,value,p.warning,now);
        p.critical=since(rule.critical,value,p.critical,now);
        long delay=config.seconds*1000L;
        var prior=active.get(key);
        boolean critical=p.critical>=0 && now-p.critical>=delay;
        boolean warning=p.warning>=0 && now-p.warning>=delay;
        if(prior!=null && value>=prior.threshold*0.95 && !critical) return;
        String level=critical?"critical":warning?"warning":"resolved";
        if(prior==null && !critical && !warning || prior!=null && prior.level.equals(level)) return;
        Double threshold=critical?rule.critical:warning?rule.warning:prior.threshold;
        change(new Event(now,id,label,metric,level,value,threshold));
    }

    private static long since(Double limit,double value,long start,long now) {
        return limit==null || value<limit ? -1 : start<0 ? now : start;
    }
}
