package local.portkit.config;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class WebConfigurationTest {
    private final Filter filter=new WebConfiguration().localOnly();

    private MockHttpServletResponse send(String method,String host,String origin,String header) throws Exception {
        var request=new MockHttpServletRequest(method,"/api/servers");
        request.setServerName("127.0.0.1");
        request.setServerPort(4781);
        request.setLocalPort(4781);
        request.addHeader("Host",host);
        if(origin!=null) request.addHeader("Origin",origin);
        if(header!=null) request.addHeader("X-PortKit",header);
        var response=new MockHttpServletResponse();
        var chain=spy(FilterChain.class);
        filter.doFilter(request,response,chain);
        return response;
    }

    @Test void redirectsLocalhostGetAndBlocksForeignHostAndUnsafeWrites() throws Exception {
        var redirect=send("GET","localhost:4781",null,null);
        assertEquals(302,redirect.getStatus());
        assertEquals("http://127.0.0.1:4781/api/servers",redirect.getHeader("Location"));
        assertEquals("no-store",redirect.getHeader("Cache-Control"));

        assertEquals(403,send("GET","example.com:4781",null,null).getStatus());
        assertEquals(403,send("GET","localhost:4782",null,null).getStatus());
        assertEquals(403,send("POST","localhost:4781","http://127.0.0.1:4781","monitor").getStatus());
        assertEquals(403,send("POST","127.0.0.1:4781",null,"monitor").getStatus());
        assertEquals(403,send("POST","127.0.0.1:4781","http://localhost:4781","monitor").getStatus());
        assertEquals(403,send("POST","127.0.0.1:4781","http://127.0.0.1:4781",null).getStatus());
        assertEquals(200,send("GET","127.0.0.1:4781",null,null).getStatus());
        assertEquals(200,send("POST","127.0.0.1:4781","http://127.0.0.1:4781","monitor").getStatus());
    }
}
