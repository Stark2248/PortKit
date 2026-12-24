package local.portkit.config;

import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class WebConfiguration {
    @Bean Filter localOnly() {
        return (request,response,chain) -> {
            var req=(HttpServletRequest)request;
            var res=(HttpServletResponse)response;
            String host="127.0.0.1:"+req.getLocalPort();
            res.setHeader("Cache-Control","no-store");
            res.setHeader("Content-Security-Policy","default-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'");
            String incoming=req.getHeader("Host");
            boolean write="POST".equals(req.getMethod());
            // Browsers typing http://localhost:4781 get a redirect to the allowed loopback host.
            // localhost is never added to the allowed list, so origin checks stay simple.
            if("GET".equals(req.getMethod()) && ("localhost:"+req.getLocalPort()).equals(incoming)) {
                String query=req.getQueryString();
                res.setStatus(HttpServletResponse.SC_FOUND);
                res.setHeader("Location","http://"+host+req.getRequestURI()+(query==null?"":"?"+query));
                return;
            }
            if (!host.equals(incoming) ||
                (write && (!("http://"+host).equals(req.getHeader("Origin")) ||
                    !"monitor".equals(req.getHeader("X-PortKit"))))) {
                res.sendError(403);
                return;
            }
            chain.doFilter(request,response);
        };
    }
}
