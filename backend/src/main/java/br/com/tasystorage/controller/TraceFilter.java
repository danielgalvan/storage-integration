package br.com.tasystorage.controller;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.slf4j.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 1)
public class TraceFilter extends OncePerRequestFilter {
    private static final Logger LOG = LoggerFactory.getLogger(TraceFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Trace trace = new Trace();
        request.setAttribute(Trace.class.getName(), trace);
        response.setHeader("X-Request-ID", trace.id.toString());
        try {
            chain.doFilter(request, response);
        } finally {
            if (request.getRequestURI().startsWith("/api/")) {
                LOG.info("requestId={} integration={} panel={} view={} attribute={} mime={} bytes={} ms={} status={} error={}",
                        trace.id, trace.consumer, trace.panel, trace.view, trace.attribute, trace.mime, trace.size,
                        trace.elapsed(), response.getStatus(), trace.failure);
            }
        }
    }
}
