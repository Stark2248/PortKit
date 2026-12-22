package local.portkit.integration;

import java.util.Locale;

// Docker diagnostics may contain signed URLs and credentials. Only send curated messages to clients.
final class DockerFailure extends IllegalStateException {
    final boolean retryRegistry;
    final boolean unsupportedProgress;

    private DockerFailure(String message, boolean retryRegistry, boolean unsupportedProgress) {
        super(message);
        this.retryRegistry=retryRegistry;
        this.unsupportedProgress=unsupportedProgress;
    }

    private static DockerFailure local(String message) { return new DockerFailure(message,false,false); }
    private static DockerFailure network(String message) { return new DockerFailure(message,true,false); }

    static DockerFailure from(String output, String command) {
        String s=output.toLowerCase(Locale.ROOT);
        if(s.contains("no space left") || s.contains("disk quota") || s.contains("not enough space"))
            return local("Docker ran out of storage. Free disk space or increase Docker’s disk limit and retry.");
        if(s.contains("port is already allocated") || s.contains("ports are not available") || s.contains("address already in use"))
            return local("Docker could not bind the host port. Choose another port or stop the process using it.");
        if(s.contains("unhealthy") || s.contains("exited") || s.contains("container is not running") ||
           command.equals("compose") && (s.contains("waiting for") || s.contains("deadline exceeded")))
            return local("The container failed its startup check. Open its logs in Docker and check the memory allocated to Docker.");
        if(s.contains("daemon socket") || s.contains("permission denied") || s.contains("dockerdesktop") ||
           s.contains("cannot connect to the docker daemon") || s.contains("error during connect") || s.contains("docker.sock"))
            return local("Docker Engine is unreachable. Start Docker and check that your account can run docker info.");
        if(s.contains("x509") || s.contains("certificate") || s.contains("digest mismatch") || s.contains("verification failed")
           || s.contains("tls:") || s.contains("checksum mismatch"))
            return local("Docker could not verify the registry or image. Check Docker’s trusted certificates and proxy settings.");
        if(s.contains("unauthorized") || s.contains("forbidden") || s.contains("access denied") || s.contains("401 ") || s.contains("403 ")
           || s.contains("authentication required") || s.contains("denied:"))
            return local("Registry access denied. Check your Docker login and registry permissions.");
        if(s.contains("toomanyrequests") || s.contains("too many requests") || s.contains("rate limit") || s.contains("429 "))
            return network("Registry rate limit reached. Sign in to Docker or retry later.");
        if(s.contains("no matching manifest") || s.contains("does not match the specified platform"))
            return local("This image has no matching build for your Docker platform. Check the engine architecture.");
        if(s.contains("manifest unknown") || s.contains("not found") && (s.contains("sha256:") || command.equals("pull")))
            return local("This image version is unavailable. Check the repository and tag or look for a PortKit update.");
        if(s.contains("unknown flag: --progress") || s.contains("unsupported progress") || s.contains("invalid progress") ||
           s.contains("unknown progress") || s.contains("invalid value") && s.contains("progress"))
            return new DockerFailure("Update Docker Compose for detailed download progress.",false,true);
        if(s.contains("not a docker command") || s.contains("unknown command: docker compose"))
            return local("Install Docker Compose v2 and verify docker compose version.");
        if(!command.equals("pull") && (s.contains("timeout") || s.contains("deadline exceeded") || s.contains("eof")))
            return local("Docker Engine did not respond. Check docker info and restart Docker if needed.");
        if(s.contains("no such host") || s.contains("temporary failure in name resolution"))
            return network("Registry DNS lookup failed. Check Docker’s DNS and VPN settings.");
        if(s.contains("timeout") || s.contains("timed out") || s.contains("deadline exceeded"))
            return network("The request timed out. Check your network and Docker proxy settings.");
        if(s.contains("eof") || s.contains("connection reset") || s.contains("connection refused") || s.contains("forcibly closed") ||
           s.contains("network is unreachable") || s.contains("proxyconnect") || s.contains("connection closed"))
            return network("Registry connection interrupted. Check your network, proxy or VPN and retry.");
        if(s.contains("500 internal") || s.contains("502 bad") || s.contains("503 service") || s.contains("504 gateway"))
            return network("Registry temporarily unavailable. Try again later.");
        return local("Docker " + command + " failed. Check Docker’s diagnostics and verify docker info.");
    }
}
