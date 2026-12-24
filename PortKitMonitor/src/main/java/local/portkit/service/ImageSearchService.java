package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.integration.DockerClient;
import local.portkit.model.ServerRequest;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.util.*;
import java.util.regex.Pattern;

@Service
public class ImageSearchService {
    public record Match(String name,boolean official,long stars,String description,String url,
                        String service,String templateImage) {}
    private static final String PART="[a-z0-9]+(?:[._-]+[a-z0-9]+)*";
    // A dot or colon in the first path component can direct Docker to another registry.
    static final Pattern REPOSITORY=Pattern.compile("(?:(?!localhost/)[a-z0-9][a-z0-9_-]*/)?"+PART);
    private final DockerClient docker;
    private final ObjectMapper json;
    private final Map<String,String> templates=new HashMap<>();

    ImageSearchService(DockerClient docker,ObjectMapper json) throws IOException {
        this.docker=docker;
        this.json=json;
        for(var type:ServiceCatalog.SERVICES) {
            var config=Templates.compose(new ServerRequest(type.id(),type.port(),"env"));
            String image=json.readTree(config).at("/services/"+type.id()+"/image").asText();
            templates.put(DockerClient.baseImage(image),type.id());
        }
    }

    public List<Match> search(String input,boolean officialOnly) {
        String query=input==null?"":input.strip().toLowerCase(Locale.ROOT);
        if(query.startsWith("docker.io/")) query=query.substring(10);
        if(query.startsWith("library/")) query=query.substring(8);
        if(query.length()>128 || !REPOSITORY.matcher(query).matches())
            throw new IllegalArgumentException("Enter a Docker Hub name such as nginx or grafana/grafana without a tag, URL or digest.");
        var args=new ArrayList<>(List.of("search","--limit","15","--format","{{json .}}"));
        if(officialOnly) args.addAll(List.of("--filter","is-official=true"));
        args.add(query);
        String output;
        try { output=docker.call(args.toArray(String[]::new)); }
        catch(IllegalStateException ex) {
            throw new IllegalStateException("Docker Hub search failed. Check that Docker is running and can reach Docker Hub, then retry.",ex);
        }
        var matches=new ArrayList<Match>();
        try {
            for(String line:output.lines().filter(s->!s.isBlank()).limit(15).toList()) {
                var item=json.readTree(line);
                String name=item.path("Name").asText("");
                if(name.length()>255 || !REPOSITORY.matcher(name).matches()) continue;
                String flag=item.path("IsOfficial").asText();
                boolean official="true".equals(flag)||"[OK]".equals(flag);
                if(officialOnly && !official) continue;
                String url="https://hub.docker.com/"+(name.contains("/")?"r/":"_/")+name;
                String image=templates.keySet().stream()
                    .filter(i->i.startsWith(name+":") || i.startsWith(name+"@")).findFirst().orElse(null);
                String description=item.path("Description").asText("").replaceAll("[\\p{Cc}\\p{Cf}]"," ");
                matches.add(new Match(name,official,item.path("StarCount").asLong(),description,url,templates.get(image),image));
            }
        } catch(IOException ex) {
            throw new IllegalStateException("Docker returned unreadable search results. Check your Docker CLI version.",ex);
        }
        return matches;
    }
}
