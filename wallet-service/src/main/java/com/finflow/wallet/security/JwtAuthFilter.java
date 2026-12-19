package com.finflow.wallet.security;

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
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.Key;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Bearer access JWT → SecurityContext. Verifies RS256 signatures with identity-service JWKS.
 * Registered only inside the security filter chain (see {@link SecurityConfig}); the raw token is never logged.
 */
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthFilter.class);

    private final JwksKeyProvider jwksKeyProvider;
    private final String issuer;

    public JwtAuthFilter(JwksKeyProvider jwksKeyProvider, String issuer) {
        this.jwksKeyProvider = jwksKeyProvider;
        this.issuer = issuer;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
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

                List<String> permissions = strings(claims.get("permissions"));
                var principal = new AuthenticatedUser(
                        Long.valueOf(claims.getSubject()),
                        claims.get("email", String.class),
                        strings(claims.get("roles")),
                        permissions,
                        longs(claims.get("orgIds")),
                        claims.get("customerStatus", String.class)
                );
                var auth = new UsernamePasswordAuthenticationToken(
                        principal,
                        null,
                        AuthorityUtils.createAuthorityList(permissions.toArray(String[]::new))
                );
                SecurityContextHolder.getContext().setAuthentication(auth);
            } catch (Exception ex) {
                log.debug("Rejected bearer token: {}", ex.getClass().getSimpleName());
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }

    private static List<String> strings(Object raw) {
        if (raw instanceof Collection<?> c) {
            return c.stream().map(String::valueOf).toList();
        }
        return List.of();
    }

    private static List<Long> longs(Object raw) {
        List<Long> result = new ArrayList<>();
        if (raw instanceof Collection<?> c) {
            for (Object o : c) {
                try {
                    result.add(Long.valueOf(String.valueOf(o)));
                } catch (NumberFormatException ignored) {
                    // non-numeric org ids are not used by wallet
                }
            }
        }
        return result;
    }
}
