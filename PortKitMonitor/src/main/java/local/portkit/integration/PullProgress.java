package local.portkit.integration;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.*;
import java.util.function.Consumer;

public record PullProgress(String stage, String image, String registry, String retryReason,
                           int layers, int downloaded, int extracted, long bytes, long total) {
    public static PullProgress stage(String stage) {
        return new PullProgress(stage,"","","",0,0,0,0,0);
    }

    static final class Tracker implements Consumer<String> {
        private static final ObjectMapper JSON=new ObjectMapper();
        private static final class Layer {
            long bytes, total;
            boolean downloaded, extracted;
        }
        private final Map<String,Layer> layers=new HashMap<>();
        private final String image, registry, reason;
        private final Consumer<PullProgress> publish;

        Tracker(String image,String registry,String reason,Consumer<PullProgress> publish) {
            this.image=image;
            this.registry=registry;
            this.reason=reason;
            this.publish=publish;
            report();
        }

        @Override public void accept(String line) {
            try {
                if(line.startsWith("{")) {
                    var event=JSON.readTree(line);
                    update(event.path("id").asText(),event.path("text").asText(),
                        event.path("current").asLong(),event.path("total").asLong());
                } else {
                    var parts=line.split(": ",2);
                    if(parts.length==2) update(parts[0],parts[1],0,0);
                }
            } catch(IOException ignored) { /* A diagnostic line is not a progress event. */ }
        }

        private void update(String id,String text,long current,long total) {
            if(!id.matches("[a-fA-F0-9]{6,64}")) return;
            var layer=layers.computeIfAbsent(id,k->new Layer());
            switch(text) {
                case "Pull complete","Already exists" -> layer.extracted=layer.downloaded=true;
                case "Extracting","Download complete","Verifying Checksum" -> layer.downloaded=true;
                case "Downloading" -> {
                    layer.bytes=current;
                    layer.total=total;
                }
                default -> { }
            }
            report();
        }

        private void report() {
            int downloaded=0, extracted=0;
            long bytes=0, total=0;
            boolean known=true;
            for(var layer:layers.values()) {
                if(layer.downloaded) downloaded++;
                if(layer.extracted) extracted++;
                if(layer.total==0 && !layer.downloaded) known=false;
                bytes+=layer.downloaded ? Math.max(layer.total,layer.bytes) : layer.bytes;
                total+=layer.total;
            }
            publish.accept(new PullProgress("pull",image,registry,reason,layers.size(),downloaded,extracted,
                bytes,known ? total : 0));
        }
    }
}
