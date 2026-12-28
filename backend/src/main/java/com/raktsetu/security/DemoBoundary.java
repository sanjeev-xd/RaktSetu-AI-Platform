package com.raktsetu.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.server.ResponseStatusException;

@Component
@Order(-90)
@ConditionalOnProperty(name="app.synthetic-demo", havingValue="true")
public class DemoBoundary extends OncePerRequestFilter {
    private final AssistanceRateLimiter registrations = new AssistanceRateLimiter(10);
    private final AssistanceRateLimiter writes = new AssistanceRateLimiter(180);
    private final AssistanceRateLimiter reads = new AssistanceRateLimiter(1200);

    public DemoBoundary(JdbcTemplate jdbc) {
        Boolean safe = jdbc.queryForObject("""
            SELECT current_database()='raktsetu_demo' AND current_user='raktsetu_persistent_app'
            AND EXISTS (SELECT FROM pg_database WHERE datname=current_database()
                        AND shobj_description(oid,'pg_database')='raktsetu:synthetic-demo:v1')
            AND NOT EXISTS (SELECT FROM public.users WHERE
                email !~ '^(admin|donor|hospital|blood_bank|demo[0-9]{4,6})@example[.]invalid$'
                OR phone !~ '^0000[0-9]{6}$' OR (role='ADMIN' AND email <> 'admin@example.invalid'))
            """, Boolean.class);
        if (!Boolean.TRUE.equals(safe)) throw new IllegalStateException("Isolated synthetic database required");
    }

    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws IOException, ServletException {
        response.setHeader("X-RaktSetu-Mode","synthetic-demo");
        response.setHeader("Referrer-Policy","no-referrer");
        String path = request.getRequestURI();
        if (!"OPTIONS".equals(request.getMethod()) && !"/api/health".equals(path)) {
            try {
                ("GET".equals(request.getMethod()) ? reads : writes).acquire(request.getRemoteAddr());
                if (path.startsWith("/api/auth/") && !path.endsWith("/login") && !"GET".equals(request.getMethod()))
                    registrations.acquire(request.getRemoteAddr());
            } catch (ResponseStatusException limited) {
                response.setStatus(429);
                response.setHeader("Retry-After","600");
                return;
            }
        }
        chain.doFilter(request,response);
    }
}
