package local.portkit.service;

import local.portkit.model.ServerRequest;
import local.portkit.model.ServiceType;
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
    static final Map<String,String> FRAMEWORKS=Map.of("spring-boot","Spring Boot","spring-boot-yml","Spring Boot YAML","django","Django","express","Express.js","env","Environment file");

    static int defaultPort(ServerRequest request) {
        if((request.port()!=null && (request.port()<1 || request.port()>65535)) ||
            request.framework()==null || !FRAMEWORKS.containsKey(request.framework()))
            throw new IllegalArgumentException("Select a supported service, port (1–65535) and framework.");
        return SERVICES.stream().filter(s->s.id().equals(request.service())).findFirst()
            .orElseThrow(()->new IllegalArgumentException("Unknown service: "+request.service())).port();
    }

    static String spec(ServerRequest request) {
        defaultPort(request);
        if(request.port()==null) throw new IllegalArgumentException("Allocate a host port before generating configuration.");
        return request.service()+":"+request.port();
    }
}
