package com.finflow.credit.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwsHeader;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.LocatorAdapter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.Key;
import java.util.Collection;
import java.util.List;

/** Verifies RS256 access tokens against identity JWKS; permissions claim becomes the granted authorities. */
@Component
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthFilter.class);

    private final JwksKeyProvider jwksKeyProvider;
    private final String issuer;

    public JwtAuthFilter(JwksKeyProvider jwksKeyProvider, @Value("${identity.issuer:finflow-identity}") String issuer) {
        this.jwksKeyProvider = jwksKeyProvider;
        this.issuer = issuer;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith("Bearer ")) {
            try {
                Claims claims = Jwts.parser()
                        .keyLocator(new LocatorAdapter<Key>() {
                            @Override
                            protected Key locate(JwsHeader jwsHeader) {
                                return jwksKeyProvider.getKey(jwsHeader.getKeyId());
                            }
                        })
                        .requireIssuer(issuer)
                        .build()
                        .parseSignedClaims(header.substring(7))
                        .getPayload();

                List<String> permissions = stringList(claims.get("permissions"));
                AuthenticatedUser principal = new AuthenticatedUser(
                        Long.valueOf(claims.getSubject()),
                        claims.get("email", String.class),
                        stringList(claims.get("roles")),
                        permissions,
                        claims.get("customerStatus", String.class));
                var auth = new UsernamePasswordAuthenticationToken(principal, null,
                        AuthorityUtils.createAuthorityList(permissions.toArray(String[]::new)));
                SecurityContextHolder.getContext().setAuthentication(auth);
            } catch (Exception ex) {
                log.debug("Rejected bearer token: {}", ex.getClass().getSimpleName());
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }

    private static List<String> stringList(Object raw) {
        if (raw instanceof Collection<?> c) {
            return c.stream().map(String::valueOf).toList();
        }
        return List.of();
    }
}
