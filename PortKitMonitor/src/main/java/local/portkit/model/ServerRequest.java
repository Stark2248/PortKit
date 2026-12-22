package local.portkit.model;

public record ServerRequest(String service,Integer port,String framework,boolean acceptSqlServerEula) {
    public ServerRequest(String service,Integer port,String framework) { this(service,port,framework,false); }
    public ServerRequest withPort(int selected) {
        return new ServerRequest(service,selected,framework,acceptSqlServerEula);
    }
}
