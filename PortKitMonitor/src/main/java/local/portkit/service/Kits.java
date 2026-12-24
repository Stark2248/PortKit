package local.portkit.service;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.core.JsonProcessingException;
import local.portkit.model.ServerRequest;
import java.util.*;
import java.util.function.Function;

/** Kits built from each service's env.txt, so every service and framework share the same settings. */
final class Kits {
    static final Map<String,String> FILES=Map.of("sqlalchemy","portkit_config.py","prisma",".env.portkit",
        "go","portkit.go","dotnet","appsettings.PortKit.json");
    private static final ObjectMapper JSON=new ObjectMapper();
    private Kits() {}

    static ObjectNode kit(String framework,List<ServerRequest> requests,Function<ServerRequest,String> env) {
        var values=new LinkedHashMap<String,String>();
        for(var request:requests) for(String line:env.apply(request).lines().toList()) {
            var pair=line.split("=",2);
            // JDBC URLs only help Java clients, which have their own kits.
            if(pair.length==2 && !line.startsWith("#") && !pair[0].startsWith("JDBC_")) values.put(pair[0],pair[1]);
        }
        String services=String.join(", ",requests.stream().map(ServerRequest::service).toList());
        String text=switch(framework) {
            case "sqlalchemy" -> python(requests,values,services);
            case "prisma" -> prisma(requests,values,services);
            case "go" -> go(requests,values,services);
            case "dotnet" -> dotnet(requests,values);
            default -> throw new IllegalArgumentException("Unknown framework: "+framework);
        };
        return JSON.createObjectNode().put("file",FILES.get(framework)).put("text",text);
    }

    private static String quote(String value) {
        try { return JSON.writeValueAsString(value); }
        catch(JsonProcessingException e) { throw new IllegalStateException(e); }
    }

    private static String python(List<ServerRequest> requests,Map<String,String> values,String services) {
        var text=new StringBuilder("# "+services+"\n");
        for(var r:requests) {
            String driver=switch(ServiceCatalog.base(r.service())) {
                case "postgres","pgvector" -> "postgresql+psycopg://app:localdev@127.0.0.1:"+r.port()+"/app";
                case "mysql" -> "mysql+pymysql://app:LocalDev42@127.0.0.1:"+r.port()+"/app";
                case "oracle" -> "oracle+oracledb://PORTKIT:LocalDev42@127.0.0.1:"+r.port()+"/?service_name=FREEPDB1";
                case "sqlserver" -> "mssql+pyodbc://sa:PortKitLocal42%21@127.0.0.1:"+r.port()
                    +"/master?driver=ODBC+Driver+18+for+SQL+Server&TrustServerCertificate=yes";
                default -> null;
            };
            if(driver==null) continue;
            text.append("# pip install sqlalchemy ").append(driver.substring(driver.indexOf('+')+1,driver.indexOf(':'))
                .replace("psycopg","\"psycopg[binary]\"")).append("\n# engine = sqlalchemy.create_engine(SQLALCHEMY_DATABASE_URL)\n");
            text.append("SQLALCHEMY_DATABASE_URL = ").append(quote(driver)).append('\n');
        }
        values.forEach((key,value)->text.append(key).append(" = ").append(quote(value)).append('\n'));
        return text.toString().stripTrailing();
    }

    private static String prisma(List<ServerRequest> requests,Map<String,String> values,String services) {
        var text=new StringBuilder("# "+services+"\n");
        String url=null,note=null;
        for(var r:requests) {
            String base=ServiceCatalog.base(r.service());
            String candidate=switch(base) {
                case "postgres","pgvector" -> "postgresql://app:localdev@127.0.0.1:"+r.port()+"/app?schema=public";
                case "mysql" -> "mysql://app:LocalDev42@127.0.0.1:"+r.port()+"/app";
                case "sqlserver" -> "sqlserver://127.0.0.1:"+r.port()+";database=master;user=sa;password=PortKitLocal42!;encrypt=true;trustServerCertificate=true";
                case "mongodb" -> "mongodb://app:LocalDev42@127.0.0.1:"+r.port()+"/app?authSource=admin";
                default -> null;
            };
            // A SQL database wins when a project also has MongoDB. Its own settings stay below.
            if(candidate==null || url!=null && base.equals("mongodb")) continue;
            url=candidate;
            note=switch(base) {
                case "mysql" -> "# prisma migrate dev also needs rights to create a shadow database. Use prisma db push without them.";
                case "mongodb" -> "# Prisma needs a MongoDB replica set for transactions and nested writes. PortKit runs one standalone server.";
                default -> null;
            };
        }
        values.remove("DATABASE_URL");
        if(url==null) text.append("# Prisma has no connector for these services. Their settings are listed for other clients.\n");
        else {
            if(note!=null) text.append(note).append('\n');
            text.append("DATABASE_URL=").append(quote(url)).append('\n');
        }
        values.forEach((key,value)->text.append(key).append('=').append(value).append('\n'));
        return text.toString().stripTrailing();
    }

    private static String go(List<ServerRequest> requests,Map<String,String> values,String services) {
        var text=new StringBuilder("package main\n\n// "+services+"\nconst (\n");
        for(var r:requests) {
            String[] dsn=switch(ServiceCatalog.base(r.service())) {
                case "postgres","pgvector" -> new String[]{"github.com/jackc/pgx/v5","postgres://app:localdev@127.0.0.1:"+r.port()+"/app?sslmode=disable"};
                case "mysql" -> new String[]{"github.com/go-sql-driver/mysql","app:LocalDev42@tcp(127.0.0.1:"+r.port()+")/app?parseTime=true"};
                case "oracle" -> new String[]{"github.com/sijms/go-ora/v2","oracle://PORTKIT:LocalDev42@127.0.0.1:"+r.port()+"/FREEPDB1"};
                case "sqlserver" -> new String[]{"github.com/microsoft/go-mssqldb","sqlserver://sa:PortKitLocal42%21@127.0.0.1:"+r.port()+"?database=master&TrustServerCertificate=true"};
                default -> null;
            };
            if(dsn!=null) text.append("\t// go get ").append(dsn[0]).append("\n\tDatabaseDSN = ").append(quote(dsn[1])).append('\n');
        }
        values.forEach((key,value)->{
            var name=new StringBuilder();
            for(String word:key.split("_")) name.append(word.charAt(0)).append(word.substring(1).toLowerCase(Locale.ROOT));
            text.append('\t').append(name).append(" = ").append(quote(value)).append('\n');
        });
        return text.append(')').toString();
    }

    private static String dotnet(List<ServerRequest> requests,Map<String,String> values) {
        var root=JSON.createObjectNode();
        var connections=JSON.createObjectNode();
        for(var r:requests) {
            String base=ServiceCatalog.base(r.service()),host="127.0.0.1",port=Integer.toString(r.port());
            String value=switch(base) {
                case "postgres","pgvector" -> "Host="+host+";Port="+port+";Database=app;Username=app;Password=localdev";
                case "mysql" -> "Server="+host+";Port="+port+";Database=app;User ID=app;Password=LocalDev42";
                case "oracle" -> "User Id=PORTKIT;Password=LocalDev42;Data Source="+host+":"+port+"/FREEPDB1";
                case "sqlserver" -> "Server="+host+","+port+";Database=master;User Id=sa;Password=PortKitLocal42!;Encrypt=True;TrustServerCertificate=True";
                case "mongodb" -> values.get("MONGODB_URI");
                case "redis" -> host+":"+port;
                case "rabbitmq" -> values.get("RABBITMQ_URL");
                default -> null;
            };
            if(value!=null) connections.put(Set.of("mongodb","redis","rabbitmq").contains(base)?base:"Default",value);
        }
        if(!connections.isEmpty()) root.set("ConnectionStrings",connections);
        var settings=root.putObject("PortKit");
        values.forEach(settings::put);
        return root.toPrettyString().replace("\r\n","\n");
    }
}
