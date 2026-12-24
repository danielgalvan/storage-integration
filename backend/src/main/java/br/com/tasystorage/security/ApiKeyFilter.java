package br.com.tasystorage.security;

import static br.com.tasystorage.exception.Failure.*;

import br.com.tasystorage.config.*;
import br.com.tasystorage.controller.Trace;
import br.com.tasystorage.exception.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

final class ApiKeyFilter extends OncePerRequestFilter {
    private final IntegrationRegistry registry;
    private final ObjectMapper mapper;
    private final StorageSettings settings;
    private final Semaphore slots;

    ApiKeyFilter(IntegrationRegistry registry, ObjectMapper mapper, StorageSettings settings) {
        this.registry = registry;
        this.mapper = mapper;
        this.settings = settings;
        slots = new Semaphore(settings.concurrentUploads());
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return !req.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        boolean acquired = false;
        Trace trace = Trace.of(request);
        try {
            var keys = Collections.list(request.getHeaders("X-API-Key"));
            var consumer = registry.authenticate(keys.size() == 1 ? keys.getFirst() : null);
            trace.consumer = consumer.name();
            SecurityContextHolder.getContext().setAuthentication(
                    UsernamePasswordAuthenticationToken.authenticated(consumer, null, List.of()));
            if ("POST".equals(request.getMethod())) {
                if (request.getContentLengthLong() > settings.maxRequestBytes()) throw FILE_TOO_LARGE.error();
                acquired = slots.tryAcquire();
                if (!acquired) throw SERVICE_UNAVAILABLE.error();
            }
            chain.doFilter(request, response);
        } catch (ApiException ex) {
            response.setStatus(ex.failure.status);
            response.setContentType("application/json");
            mapper.writeValue(response.getOutputStream(), trace.error(ex.failure));
        } finally {
            if (acquired) slots.release();
        }
    }
}
