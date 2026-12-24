package local.portkit.model;

import java.util.List;
import java.util.Map;

public record CustomImageRequest(String repository,String tag,int containerPort,Integer port,boolean confirmed,
                                 Map<String,String> environment,String volumeName,String volumePath,
                                 List<String> command) {
    public CustomImageRequest(String repository,String tag,int containerPort,Integer port,boolean confirmed) {
        this(repository,tag,containerPort,port,confirmed,null,null,null,null);
    }
}
