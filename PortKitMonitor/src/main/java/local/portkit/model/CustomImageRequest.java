package local.portkit.model;

public record CustomImageRequest(String repository,String tag,int containerPort,Integer port,boolean confirmed) {}
