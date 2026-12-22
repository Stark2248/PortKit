package local.portkit.integration;

import com.fasterxml.jackson.databind.*;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

@Component
public class DockerMetrics {
    public record Usage(double cpu,double memory) {}
    public record Layer(double size,Set<String> volumes) {}
    public record Storage(long time,Map<String,Layer> layers,Map<String,Double> volumes) {
        public Double total(Set<String> ids) {
            var names=new HashSet<String>();
            double sum=0;
            for(String id:ids) {
                var layer=layers.get(id);
                if(layer==null) return null;
                sum+=layer.size();
                names.addAll(layer.volumes());
            }
            for(String name:names) {
                if(!volumes.containsKey(name)) return null;
                sum+=volumes.get(name);
            }
            return sum;
        }
    }
    private final DockerClient docker;
    private final ObjectMapper json;
    private static final Pattern SIZE=Pattern.compile("([0-9]+(?:\\.[0-9]+)?)\\s*([kKMGTPE]?)(i?)B");

    public DockerMetrics(DockerClient docker,ObjectMapper json) {
        this.docker=docker;
        this.json=json;
    }

    static double mib(String size) {
        var m=SIZE.matcher(size.strip());
        if(!m.matches()) throw new IllegalArgumentException("Unknown Docker size");
        int power=m.group(2).isEmpty()?0:"KMGTPE".indexOf(m.group(2).toUpperCase(Locale.ROOT))+1;
        double value=Double.parseDouble(m.group(1))*Math.pow(m.group(3).isEmpty()?1000:1024,power)/1048576;
        if(!Double.isFinite(value)) throw new IllegalArgumentException("Invalid size");
        return value;
    }

    public Map<String,Usage> stats(Set<String> ids) throws IOException {
        // Without explicit IDs Docker would report unrelated containers.
        if(ids.isEmpty()) return Map.of();
        var args=new ArrayList<>(List.of("stats","--no-stream","--no-trunc","--format","{{json .}}"));
        args.addAll(ids);
        var result=new HashMap<String,Usage>();
        for(String line:docker.call(args.toArray(String[]::new)).lines().toList()) {
            var data=json.readTree(line);
            String id=data.path("ID").asText();
            if(!ids.contains(id)) continue;
            try {
                double cpu=Double.parseDouble(data.path("CPUPerc").asText().replace("%",""));
                var mem=data.path("MemUsage").asText().split("/");
                if(Double.isFinite(cpu) && cpu>=0 && mem.length==2 && mib(mem[1])>0)
                    result.put(id,new Usage(cpu,mib(mem[0])));
            } catch(IllegalArgumentException ignored) { /* Missing readings are never zero usage. */ }
        }
        return result;
    }

    public Storage storage(Set<String> ids) throws IOException {
        var df=json.readTree(docker.call("system","df","-v","--format","json"));
        var layers=new HashMap<String,Layer>();
        var volumes=new HashMap<String,Double>();
        for(var item:df.path("Containers")) {
            String id=item.path("ID").asText();
            if(!ids.contains(id)) continue;
            try {
                var names=new HashSet<String>();
                for(String name:item.path("Mounts").asText("").split(",")) if(!name.isBlank()) names.add(name.strip());
                if(names.size()!=item.path("LocalVolumes").asInt(-1)) continue;
                layers.put(id,new Layer(mib(item.path("Size").asText().split(" \\(")[0]),names));
            } catch(IllegalArgumentException ignored) { /* An unsupported size stays unavailable. */ }
        }
        for(var volume:df.path("Volumes")) {
            try { volumes.put(volume.path("Name").asText(),mib(volume.path("Size").asText())); }
            catch(IllegalArgumentException ignored) { /* Some volume drivers cannot report size. */ }
        }
        return new Storage(System.currentTimeMillis(),layers,volumes);
    }
}
