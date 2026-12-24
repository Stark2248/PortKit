package local.portkit.service;

import com.fasterxml.jackson.databind.JsonNode;
import local.portkit.model.ServerRequest;
import java.io.IOException;
import java.net.*;
import java.nio.file.*;
import java.util.*;

final class PortAllocator {
    private final Set<Integer> reserved=new HashSet<>();
    private final Map<String,Integer> existing=new HashMap<>();

    PortAllocator(Iterable<? extends JsonNode> rows,Path project) {
        for(var row:rows) {
            int port=row.path("port").asInt();
            reserved.add(port);
            if(project!=null && project.toString().equals(row.path("dir").asText()))
                existing.put(row.path("service").asText(),port);
        }
    }

    // Reserve explicit ports first, regardless of the order in the manifest.
    List<ServerRequest> project(List<ServerRequest> requests) {
        var assigned=new HashSet<Integer>();
        for(var request:requests) {
            Integer fixed=request.port()!=null?request.port():existing.get(ServiceCatalog.base(request.service()));
            if(fixed!=null && !assigned.add(fixed))
                throw new IllegalArgumentException("Duplicate port: "+fixed+". Select different project ports.");
        }
        reserved.addAll(assigned);
        var result=new ArrayList<ServerRequest>();
        for(var request:requests) {
            if(request.port()!=null) result.add(request);
            else if(existing.containsKey(ServiceCatalog.base(request.service())))
                result.add(request.withPort(existing.get(ServiceCatalog.base(request.service()))));
            else result.add(allocate(request,null));
        }
        return result;
    }

    ServerRequest allocate(ServerRequest request,Path dashboardRoot) {
        int first=ServiceCatalog.defaultPort(request);
        if(request.port()!=null) return request;
        return request.withPort(next(first,dashboardRoot,request.service()));
    }

    int custom(Integer port,int internal) {
        if(port==null) {
            if(internal>=1024 && !reserved.contains(internal) && available(internal)) return internal;
            return next(8080,null,"custom");
        }
        if(reserved.contains(port) || !available(port))
            throw new IllegalStateException("Port "+port+" is unavailable. Leave the host port blank to pick a free one.");
        return port;
    }

    private int next(int first,Path dashboardRoot,String service) {
        for(int port=first;port<=65535;port++) {
            if(reserved.contains(port)) continue;
            // A dropped dashboard project may still own a volume with user data.
            if(dashboardRoot!=null && Files.exists(dashboardRoot.resolve(service+"-"+port),LinkOption.NOFOLLOW_LINKS))
                continue;
            if(available(port)) {
                reserved.add(port);
                return port;
            }
        }
        throw new IllegalStateException("No free host port found. Enter an available port manually.");
    }

    static boolean available(int port) {
        try(var socket=new ServerSocket()) {
            socket.setReuseAddress(false);
            socket.bind(new InetSocketAddress("127.0.0.1",port));
            return true;
        } catch(IOException e) { return false; }
    }
}
