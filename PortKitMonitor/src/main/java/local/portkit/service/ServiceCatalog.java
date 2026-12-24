package local.portkit.service;

import local.portkit.model.ServerRequest;
import local.portkit.model.ServiceType;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ServiceCatalog {
    private ServiceCatalog() {}

    static final List<ServiceType> SERVICES=List.of(
        new ServiceType("postgres","PostgreSQL",5432),new ServiceType("pgvector","PostgreSQL + pgvector",5432),
        new ServiceType("oracle","Oracle Database Free",1521),
        new ServiceType("redis","Redis",6379),new ServiceType("kafka","Apache Kafka",9092),
        new ServiceType("mongodb","MongoDB",27017),new ServiceType("mysql","MySQL",3306),
        new ServiceType("rabbitmq","RabbitMQ",5672),new ServiceType("elasticsearch","Elasticsearch",9200),
        new ServiceType("minio","MinIO",9000),new ServiceType("keycloak","Keycloak",8080),
        new ServiceType("mailpit","Mailpit",1025),new ServiceType("localstack","LocalStack Community",4566),
        new ServiceType("sqlserver","SQL Server Developer",1433),new ServiceType("prometheus","Prometheus",9090),
        new ServiceType("grafana","Grafana",3000));
    // Insertion order is part of the UI contract: the framework dropdown must not reshuffle.
    static final Map<String,String> FRAMEWORKS;
    static {
        var names=new LinkedHashMap<String,String>();
        names.put("spring-boot","Spring Boot");
        names.put("spring-boot-yml","Spring Boot YAML");
        names.put("django","Django");
        names.put("express","Express.js");
        names.put("env","Environment file");
        names.put("sqlalchemy","Python (FastAPI, Flask, SQLAlchemy)");
        names.put("prisma","Prisma");
        names.put("go","Go");
        names.put("dotnet",".NET");
        FRAMEWORKS=Collections.unmodifiableMap(names);
    }
    // The first version is the template's default. Each entry needs a pinned mirror in ImagePuller.
    static final Map<String,List<String>> VERSIONS=Map.of(
        "postgres",List.of("16","17"),
        "mysql",List.of("8.4","8.0"),
        "mongodb",List.of("8.0","7.0"));

    /** "postgres@17" names a service and its version. Docker only sees the base name. */
    static String base(String service) {
        int at=service==null?-1:service.indexOf('@');
        return at<0?service:service.substring(0,at);
    }

    static String version(String service) {
        int at=service==null?-1:service.indexOf('@');
        return at<0?"":service.substring(at+1);
    }

    /** Volume suffix. Unversioned services keep the name used by every earlier release. */
    static String volumePart(String service) {
        return version(service).isEmpty()?service:base(service)+"-"+version(service);
    }

    static String volumePart(JsonNode row) {
        String volume=row.path("volume").asText();
        return volume.isEmpty()?row.path("service").asText():volume;
    }

    /** Every volume suffix PortKit can create for a managed service. */
    static List<String> volumeParts(String base) {
        var parts=new ArrayList<>(List.of(base));
        VERSIONS.getOrDefault(base,List.of()).forEach(version->parts.add(base+"-"+version));
        return parts;
    }

    static boolean isDataVolume(String part) {
        return SERVICES.stream().anyMatch(s->volumeParts(s.id()).contains(part));
    }

    static String image(String base,String version) {
        return switch(base) {
            case "postgres" -> "postgres:"+version+"-alpine";
            case "mysql" -> "mysql:"+version;
            case "mongodb" -> "mongo:"+version;
            default -> throw new IllegalArgumentException("Unsupported version for "+base+": "+version);
        };
    }

    static int defaultPort(ServerRequest request) {
        if((request.port()!=null && (request.port()<1 || request.port()>65535)) ||
            request.framework()==null || !FRAMEWORKS.containsKey(request.framework()))
            throw new IllegalArgumentException("Select a supported service, port (1–65535) and framework.");
        // Custom images come from a project manifest, which names the image separately.
        if("custom".equals(request.service())) return 8080;
        String base=base(request.service()),version=version(request.service());
        var type=SERVICES.stream().filter(s->s.id().equals(base)).findFirst()
            .orElseThrow(()->new IllegalArgumentException("Unknown service: "+base));
        if(request.service().contains("@") && !VERSIONS.getOrDefault(base,List.of()).contains(version))
            throw new IllegalArgumentException("Unsupported version for "+base+": "+version+". "
                +(VERSIONS.containsKey(base)?"Choose "+String.join(" or ",VERSIONS.get(base))+".":"This service has one version."));
        return type.port();
    }

    static String spec(ServerRequest request) {
        defaultPort(request);
        if(request.port()==null) throw new IllegalArgumentException("Allocate a host port before generating configuration.");
        return request.service()+":"+request.port();
    }
}
