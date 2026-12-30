package com.urbanpulse.externaldata.web;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.RequestPath;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.pattern.*;
import tools.jackson.databind.json.JsonMapper;

/** Mismo patrón MVC que auditoría: también protege /%69nternal y parámetros de matriz. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE+10)
class ServiceKeyFilter extends OncePerRequestFilter {
    private static final PathPattern INTERNAL=PathPatternParser.defaultInstance.parse("/internal/**");
    private final byte[] key;
    private final JsonMapper mapper;
    ServiceKeyFilter(@Value("${external-data.service-key:}") String key,JsonMapper mapper) {
        this.key=key.getBytes(StandardCharsets.UTF_8);this.mapper=mapper;
    }
    @Override protected boolean shouldNotFilter(HttpServletRequest request) {
        return !INTERNAL.matches(RequestPath.parse(request.getRequestURI(),request.getContextPath()).pathWithinApplication());
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain)
            throws ServletException,IOException {
        String received=request.getHeader("X-Service-Key");
        if(key.length>0 && received!=null && MessageDigest.isEqual(key,received.getBytes(StandardCharsets.UTF_8))) {
            // Limita también un cuerpo chunked antes de su deserialización.
            byte[] body=request.getInputStream().readNBytes(256*1024+1);
            if(body.length<=256*1024) {
                chain.doFilter(new HttpServletRequestWrapper(request) {
                    @Override public ServletInputStream getInputStream() {
                        var input=new ByteArrayInputStream(body);
                        return new ServletInputStream() {
                            public int read() { return input.read(); }
                            public boolean isFinished(){return input.available()==0;}
                            public boolean isReady(){return true;}
                            public void setReadListener(ReadListener listener){throw new UnsupportedOperationException();}
                        };
                    }
                },response);return;
            }
            write(response,413,"PAYLOAD_TOO_LARGE");return;
        }
        write(response,401,"INVALID_SERVICE_KEY");
    }
    private void write(HttpServletResponse response,int status,String code) throws IOException {
        response.setStatus(status);response.setContentType("application/problem+json");response.setCharacterEncoding("UTF-8");
        response.getWriter().write(mapper.writeValueAsString(ResolutionProblemHandler.problem(status,code).getBody()));
    }
}
