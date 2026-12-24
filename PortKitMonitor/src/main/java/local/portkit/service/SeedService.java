package local.portkit.service;

import local.portkit.integration.DockerClient;
import org.springframework.stereotype.Service;
import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

/** Streams a script to the database client inside a running container. */
@Service
public class SeedService {
    // Credentials come from the container's own environment, never from the command line of this machine.
    private static final Map<String,String> CLIENTS=Map.of(
        "postgres","exec psql -X -q -v ON_ERROR_STOP=1 -U \"$POSTGRES_USER\" -d \"$POSTGRES_DB\" -f - >/dev/null",
        "pgvector","exec psql -X -q -v ON_ERROR_STOP=1 -U \"$POSTGRES_USER\" -d \"$POSTGRES_DB\" -f - >/dev/null",
        "mysql","MYSQL_PWD=\"$MYSQL_PASSWORD\" exec mysql --default-character-set=utf8mb4 -u\"$MYSQL_USER\" \"$MYSQL_DATABASE\" >/dev/null",
        "mongodb","f=$(mktemp); trap 'rm -f \"$f\"' EXIT; cat >\"$f\"; mongosh --quiet --host 127.0.0.1 -u \"$MONGO_INITDB_ROOT_USERNAME\" "
            +"-p \"$MONGO_INITDB_ROOT_PASSWORD\" --authenticationDatabase admin app --file \"$f\" 2>&1 >/dev/null");
    private static final Pattern LINE=Pattern.compile("(?:<stdin>:|at line |\\((?=[0-9]+:[0-9]+\\)))([0-9]+)");
    private final ServerService servers;
    private final DockerClient docker;

    SeedService(ServerService servers,DockerClient docker) {
        this.servers=servers;
        this.docker=docker;
    }

    public void seed(String id,InputStream script) {
        if(!id.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Invalid server ID.");
        var row=servers.list().get(id);
        if(row==null) throw new IllegalArgumentException("Server no longer exists. Refresh and try again.");
        String client=CLIENTS.get(row.path("service").asText());
        if(client==null) throw new IllegalArgumentException("Seed files work with PostgreSQL, pgvector, MySQL and MongoDB.");
        servers.requireFree(id);
        if(!"running".equals(row.path("state").asText()) || !"healthy".equals(row.path("health").asText()))
            throw new IllegalStateException("Start the server and wait until it is healthy before loading a seed file.");
        var result=docker.feed(script,"exec","-i",id,"sh","-c",client);
        if(result.exit()!=0) throw new IllegalArgumentException(explain(result.errors()));
    }

    static String explain(String errors) {
        String detail=errors.lines().filter(line->line.toLowerCase(Locale.ROOT).contains("error")).findFirst().orElse("").strip();
        if(detail.isEmpty()) return "The database rejected the seed file. Earlier statements may already be applied.";
        var line=LINE.matcher(detail);
        String message=detail.substring(Math.max(0,detail.toLowerCase(Locale.ROOT).indexOf("error")));
        if(message.length()>300) message=message.substring(0,300)+"…";
        return "The seed file stopped"+(line.find()?" at line "+line.group(1):"")+". "+message+"\nEarlier statements may already be applied.";
    }
}
