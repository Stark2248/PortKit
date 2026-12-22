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
            boolean write="POST".equals(req.getMethod());
            if (!host.equals(req.getHeader("Host")) ||
                (write && (!("http://"+host).equals(req.getHeader("Origin")) ||
                    !"monitor".equals(req.getHeader("X-PortKit"))))) {
                res.sendError(403);
                return;
            }
            chain.doFilter(request,response);
        };
    }
}
