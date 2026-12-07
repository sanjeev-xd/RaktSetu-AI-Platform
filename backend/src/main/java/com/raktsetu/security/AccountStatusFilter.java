package com.raktsetu.security;

import com.raktsetu.repository.UserRepository;
import com.raktsetu.service.AccountSessionService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.UUID;
import org.springframework.dao.DataAccessException;

/** Enforces account deactivation against already-issued stateless JWTs. */
public class AccountStatusFilter extends OncePerRequestFilter {
    private final UserRepository users;
    private final AccountSessionService sessions;

    public AccountStatusFilter(UserRepository users, AccountSessionService sessions) {
        this.users = users;
        this.sessions = sessions;
    }
    @Override protected void doFilterInternal(HttpServletRequest request,HttpServletResponse response,FilterChain chain) throws ServletException, IOException {
        if(SecurityContextHolder.getContext().getAuthentication() instanceof JwtAuthenticationToken auth){
            boolean current;
            try {
                current = isCurrent(auth);
            } catch (DataAccessException failure) {
                SecurityContextHolder.clearContext();
                response.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
                return;
            }
            if (current) {
                chain.doFilter(request, response);
                return;
            }
            SecurityContextHolder.clearContext();
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }
        chain.doFilter(request,response);
    }

    private boolean isCurrent(JwtAuthenticationToken auth) {
        var token = auth.getToken();
        Object version = token.getClaims().get(JwtService.AUTHENTICATION_VERSION);
        if (!(version instanceof Integer || version instanceof Long) || ((Number) version).longValue() < 1
                || !(token.getClaims().get("userId") instanceof String identity)) return false;
        UUID id;
        try {
            id = UUID.fromString(identity);
        } catch (IllegalArgumentException failure) {
            return false;
        }
        if (!id.toString().equals(identity)) return false;
        var account = users.findById(id).orElse(null);
        return account != null && account.isEnabled() && account.getEmail().equals(token.getSubject())
                && java.util.List.of(account.getRole().name()).equals(token.getClaims().get("roles"))
                && !sessions.isDeletionRestricted(id)
                && sessions.version(id) == ((Number) version).longValue();
    }
}
