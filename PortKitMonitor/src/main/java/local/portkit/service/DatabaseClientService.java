package local.portkit.service;

import local.portkit.integration.DesktopClients;
import local.portkit.integration.DesktopClients.Connection;
import local.portkit.model.ServerRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class DatabaseClientService {
    private final ServerService engine;
    private final ObjectMapper json;
    private final DesktopClients desktop;

    public DatabaseClientService(ServerService engine,ObjectMapper json,DesktopClients desktop) {
        this.engine=engine;
        this.json=json;
        this.desktop=desktop;
    }

    public Map<String,String> clients(String service) { return desktop.clients(service); }

    public Map<String,Object> pgAdminProfile(String id) {
        try {
            var c=connection(id);
            if(c.oracle() || c.sqlServer()) throw new IllegalArgumentException("pgAdmin requires PostgreSQL.");
            return c.profile();
        } catch(IOException e) {
            throw new IllegalStateException("Could not read the database configuration.",e);
        }
    }

    public String open(String id,String client) {
        try {
            return desktop.open(connection(id),client);
        } catch(IOException ex) {
            throw new IllegalStateException("Could not read the database configuration.",ex);
        }
    }

    Connection connection(String id) throws IOException {
        for(var row:engine.refresh()) {
            if(!id.equals(row.path("id").asText())) continue;
            String service=row.path("service").asText();
            if(!Set.of("postgres","pgvector","oracle","sqlserver").contains(service))
                throw new IllegalArgumentException("Choose a PostgreSQL, Oracle or SQL Server database.");
            if(!"running".equals(row.path("state").asText()) || !"healthy".equals(row.path("health").asText()))
                throw new IllegalStateException("Start the server and wait until it is healthy.");
            int port=row.path("port").asInt();
            if(service.equals("sqlserver")) return new Connection(port,"master","sa",false,true);
            var env=json.readTree(Templates.compose(new ServerRequest(service,port,"env")))
                .path("services").path(service).path("environment");
            if(service.equals("oracle"))return new Connection(port,"FREEPDB1",env.get("APP_USER").asText(),true);
            return new Connection(port,env.get("POSTGRES_DB").asText(),env.get("POSTGRES_USER").asText());
        }
        throw new IllegalArgumentException("Server no longer available.");
    }

}
