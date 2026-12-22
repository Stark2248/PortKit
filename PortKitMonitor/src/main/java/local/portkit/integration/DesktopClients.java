package local.portkit.integration;

import com.fasterxml.jackson.databind.*;
import java.io.*;
import local.portkit.platform.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

@Component
public class DesktopClients {
    private final ObjectMapper json;
    private final DesktopApps apps=DesktopApps.current();
    private final Path pg=apps.windowsPgAdmin();
    private final Path python=pg.resolve("python/python.exe");
    private final Path setup=pg.resolve("web/setup.py");

    public DesktopClients(ObjectMapper json) { this.json=json; }

    private boolean canRegister(Path target) {
        return apps.host()==HostPlatform.WINDOWS && target.equals(pg.resolve("runtime/pgAdmin4.exe"))
            && System.getenv("APPDATA")!=null && Files.isRegularFile(python) && Files.isRegularFile(setup);
    }

    public Map<String,String> clients(String service) {
        var result=new LinkedHashMap<String,String>();
        if(!Set.of("postgres","pgvector","oracle","sqlserver").contains(service))return result;
        if(Set.of("postgres","pgvector").contains(service) && apps.find("pgadmin").isPresent()) result.put("pgadmin","pgAdmin 4");
        if(!service.equals("sqlserver") && apps.find("sqldeveloper").isPresent()) result.put("sqldeveloper","Oracle SQL Developer");
        if(apps.find("dbeaver").isPresent()) result.put("dbeaver","DBeaver");
        if(apps.find("dbvis").isPresent()) result.put("dbvis","DbVisualizer");
        return result;
    }

    public record Connection(int port,String database,String user,boolean oracle,boolean sqlServer) {
        public Connection(int port,String database,String user,boolean oracle) { this(port,database,user,oracle,false); }
        public Connection(int port,String database,String user) { this(port,database,user,false); }
        String name() { return "PostgreSQL "+port; }
        public Map<String,Object> profile() {
            return Map.of("Servers",Map.of("1",Map.of("Name",name(),"Group","PortKit","Host","127.0.0.1",
                "Port",port,"Username",user,"MaintenanceDB",database,"ConnectionParameters",Map.of("sslmode","prefer"))));
        }
        public String dbeaverSpec() {
            if(sqlServer)return "driver=sqlserver|url=jdbc:sqlserver://127.0.0.1:"+port+";databaseName=master;encrypt=true;trustServerCertificate=true|user=sa|name=PortKit "+port+"|save=false";
            if(oracle)return "driver=oracle|url=jdbc:oracle:thin:@//127.0.0.1:"+port+"/"+database+"|user="+user+"|name=PortKit "+port+"|save=false";
            return "driver=postgresql|host=127.0.0.1|port="+port+"|database="+database+"|user="+user+"|name=PortKit "+port+"|save=false";
        }
    }

    // Use pgAdmin's packaged interpreter and libraries in desktop mode.
    private static final String BOOTSTRAP="import os,sys,runpy,builtins;dll=os.add_dll_directory(sys.argv.pop(1));sys.argv.pop(0);builtins.SERVER_MODE=False;runpy.run_path(sys.argv[0],run_name='__main__')";
    // Inspect only the named PortKit registration. All writes go through pgAdmin's importer.
    private static final String LOOKUP="""
        import sqlite3,sys,pathlib
        db=sqlite3.connect(pathlib.Path(sys.argv[1]).as_uri()+'?mode=ro',uri=True)
        rows=db.execute("SELECT s.host,s.port,s.maintenance_db,s.username FROM server s JOIN servergroup g ON s.servergroup_id=g.id WHERE g.name='PortKit' AND s.name=?",(sys.argv[2],)).fetchall()
        expected=('127.0.0.1',int(sys.argv[3]),sys.argv[4],sys.argv[5])
        sys.exit(0 if rows==[expected] else 10 if not rows else 11)
        """;

    private int tool(Path data,String script,String... args) throws IOException,InterruptedException {
        var command=new ArrayList<>(List.of(python.toString(),"-I","-"));
        command.addAll(List.of(args));
        var builder=new ProcessBuilder(command).directory(pg.resolve("runtime").toFile())
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD);
        builder.environment().put("APPDATA",data.toString());
        builder.environment().put("PATH",pg.resolve("runtime")+File.pathSeparator+System.getenv("PATH"));
        var p=builder.start();
        try {
            try(var in=p.getOutputStream()) { in.write(script.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
            if(!p.waitFor(90,TimeUnit.SECONDS)) throw new IllegalStateException("pgAdmin registration timed out.");
            return p.exitValue();
        } finally { if(p.isAlive())p.destroy(); }
    }

    private boolean registered(Path data,Path db,Connection c) throws IOException,InterruptedException {
        return switch(tool(data,LOOKUP,db.toString(),c.name(),String.valueOf(c.port()),c.database(),c.user())) {
            case 0 -> true;
            case 10 -> false;
            case 11 -> throw new IllegalStateException("A different pgAdmin entry has this name. Rename it in the PortKit group first.");
            default -> throw new IllegalStateException("Unable to check the pgAdmin desktop profile. Open pgAdmin once and try again.");
        };
    }

    public synchronized void register(Path data,Connection c) throws IOException,InterruptedException {
        Path db=data.resolve("pgAdmin/pgadmin4.db");
        if(!Files.isRegularFile(db)) throw new IllegalStateException("Open pgAdmin once to initialize your desktop profile, then retry.");
        if(registered(data,db,c))return;
        Path profile=Files.createTempFile("portkit-",".json");
        try {
            json.writeValue(profile.toFile(),c.profile());
            int exit=tool(data,BOOTSTRAP,pg.resolve("runtime").toString(),setup.toString(),
                "load-servers",profile.toString(),"--sqlite-path",db.toString());
            if(exit!=0 || !registered(data,db,c)) throw new IllegalStateException("pgAdmin could not register the server. Close pgAdmin and retry.");
        } finally { Files.deleteIfExists(profile); }
    }

    public String open(Connection c,String client) {
        try {
            if(!clients(c.sqlServer()?"sqlserver":c.oracle()?"oracle":"postgres").containsKey(client))throw new IllegalArgumentException("Database client unavailable for this service.");
            Path target=apps.find(client).orElseThrow(IOException::new);
            if(client.equals("sqldeveloper")) {
                launch(target);
                return c.oracle()
                    ? "Choose New Connection → Basic. Use 127.0.0.1, port "+c.port()+" and Service name "+c.database()+". Enter the credentials below."
                    : "Add the PostgreSQL JDBC driver under Tools → Preferences → Database → Third Party JDBC Drivers, then configure the PostgreSQL connection manually.";
            }
            if(client.equals("pgadmin")) {
                if(!canRegister(target)) {
                    launch(target);
                    return "Download the pgAdmin profile below and import it using Tools → Import/Export Servers. Enter the password when prompted.";
                }
                register(Path.of(System.getenv("APPDATA")),c);
                launch(target);
                return "In pgAdmin, refresh the server tree and double-click PortKit → "+c.name()+". Enter the database password when prompted.";
            }
            if(client.equals("dbvis")) {
                launch(target);
                return "In DbVisualizer, create a database connection and paste the JDBC URL. Use the username and password below.";
            }
            launch(target,"-con",c.dbeaverSpec());
            return "Check DBeaver for PortKit "+c.port()+". Enter the database password when prompted.";
        } catch(InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Client launch interrupted.");
        } catch(IOException ex) {
            throw new IllegalStateException("Could not open the database client. Check the desktop installation.");
        }
    }

    private void launch(Path executable,String... args) throws IOException {
        var command=apps.command(executable,args);
        new ProcessBuilder(command).directory(executable.getParent().toFile())
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
    }

}
