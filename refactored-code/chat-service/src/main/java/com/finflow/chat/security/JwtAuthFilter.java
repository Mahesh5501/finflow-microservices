package com.finflow.chat.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwsHeader;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.LocatorAdapter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.Key;
import java.util.Collection;
import java.util.List;

@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwksKeyProvider jwksKeyProvider;
    private final String issuer;

    public JwtAuthFilter(JwksKeyProvider jwksKeyProvider, @Value("${identity.issuer:finflow-identity}") String issuer) {
        this.jwksKeyProvider = jwksKeyProvider;
        this.issuer = issuer;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        String socketToken = request.getRequestURI().startsWith("/ws/") ? request.getParameter("access_token") : null;
        if (header == null && socketToken != null && !socketToken.isBlank()) {
            header = "Bearer " + socketToken;
        }
        if (header != null && header.startsWith("Bearer ")
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            try {
                Claims claims = Jwts.parser()
                        .keyLocator(new LocatorAdapter<Key>() {
                            @Override
                            protected Key locate(JwsHeader jwsHeader) {
                                return jwksKeyProvider.getKey(jwsHeader.getKeyId());
                            }
                        })
                        .requireIssuer(issuer)
                        .clockSkewSeconds(30)
                        .build()
                        .parseSignedClaims(header.substring(7))
                        .getPayload();
                List<String> permissions = stringList(claims.get("permissions"));
                AuthenticatedUser principal = new AuthenticatedUser(Long.valueOf(claims.getSubject()), permissions);
                var authorities = permissions.stream().map(SimpleGrantedAuthority::new).toList();
                SecurityContextHolder.getContext().setAuthentication(
                        new UsernamePasswordAuthenticationToken(principal, null, authorities));
            } catch (Exception ex) {
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }

    private static List<String> stringList(Object raw) {
        if (raw instanceof Collection<?> values) {
            return values.stream().map(String::valueOf).toList();
        }
        return List.of();
    }
}
