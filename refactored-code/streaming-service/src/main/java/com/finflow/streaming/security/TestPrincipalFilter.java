package com.finflow.streaming.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/** Test-only caller. Production leaves {@code finflow.security.test-principal} false, so this bean is absent. */
@Component
@ConditionalOnProperty(name = "finflow.security.test-principal", havingValue = "true")
public class TestPrincipalFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Test-User-Id";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String raw = request.getHeader(HEADER);
        if (raw == null || raw.isBlank()) {
            raw = request.getParameter("testUserId");
        }
        if (raw != null && !raw.isBlank() && SecurityContextHolder.getContext().getAuthentication() == null) {
            long userId = Long.parseLong(raw.trim());
            AuthenticatedUser principal = new AuthenticatedUser(userId, List.of("stream:read", "stream:write"));
            var authorities = principal.permissions().stream().map(SimpleGrantedAuthority::new).toList();
            SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(principal, null, authorities));
        }
        filterChain.doFilter(request, response);
    }
}
