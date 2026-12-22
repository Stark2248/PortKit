package local.portkit.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import local.portkit.integration.DockerClient;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.util.*;

@Service
public class LocalStackService {
    private final DockerClient docker;
    private final ServerService servers;
    private final ObjectMapper json;

    LocalStackService(DockerClient docker,ServerService servers,ObjectMapper json) {
        this.docker=docker;
        this.servers=servers;
        this.json=json;
    }

    public Map<String,List<String>> resources(String id) {
        var row=servers.list().get(id);
        if(row==null || !"localstack".equals(row.path("service").asText()))
            throw new IllegalArgumentException("Select a managed LocalStack server.");
        if(!"running".equals(row.path("state").asText()) || !"healthy".equals(row.path("health").asText()))
            throw new IllegalStateException("Wait for LocalStack to become healthy.");
        var result=new LinkedHashMap<String,List<String>>();
        result.put("S3 buckets",list(id,"s3api","list-buckets","Buckets[].Name"));
        result.put("SQS queues",list(id,"sqs","list-queues","QueueUrls"));
        result.put("SNS topics",list(id,"sns","list-topics","Topics[].TopicArn"));
        result.put("DynamoDB tables",list(id,"dynamodb","list-tables","TableNames"));
        return result;
    }

    private List<String> list(String id,String api,String operation,String query) {
        String output=docker.call("exec",id,"awslocal","--region","us-east-1",api,operation,
            "--query",query,"--output","json");
        try {
            var names=new ArrayList<String>();
            for(var value:json.readTree(output)) names.add(value.asText());
            return names;
        } catch(IOException ex) {
            throw new IllegalStateException("LocalStack returned an invalid resource list.");
        }
    }
}
