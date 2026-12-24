package local.portkit.service;

import java.net.URI;
import java.net.http.*;
import java.time.Duration;

/** Chainguard MinIO is minimal and has no verified HTTP client inside the container.
 *  The monitor probes the published loopback port instead of trusting `minio --version`. */
final class MinioHealth {
    private static final HttpClient CLIENT=HttpClient.newBuilder()
        .proxy(HttpClient.Builder.NO_PROXY).connectTimeout(Duration.ofSeconds(2)).followRedirects(HttpClient.Redirect.NEVER).build();

    private MinioHealth() {}

    static boolean ready(int port) {
        if(port<1 || port>65535) return false;
        var request=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+"/minio/health/ready"))
            .timeout(Duration.ofSeconds(2)).GET().build();
        try {
            return CLIENT.send(request,HttpResponse.BodyHandlers.discarding()).statusCode()==200;
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch(java.io.IOException e) {
            return false;
        }
    }
}
