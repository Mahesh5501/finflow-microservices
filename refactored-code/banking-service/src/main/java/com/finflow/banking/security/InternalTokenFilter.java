package com.finflow.banking.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.banking.common.web.Problems;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Guards {@code /internal/**}: header {@code X-Internal-Token} must equal env INTERNAL_API_TOKEN (constant-time compare). */
@Component
public class InternalTokenFilter extends OncePerRequestFilter {

    public static final String HEADER = "X-Internal-Token";
    public static final String INTERNAL_PRINCIPAL = "internal-service";
    private static final Logger log = LoggerFactory.getLogger(InternalTokenFilter.class);

    private final byte[] expectedToken;
    private final ObjectMapper objectMapper;

    public InternalTokenFilter(@Value("${finflow.security.internal-token:}") String internalToken,
                               ObjectMapper objectMapper) {
        this.expectedToken = internalToken == null ? new byte[0] : internalToken.getBytes(StandardCharsets.UTF_8);
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith(request.getContextPath() + "/internal/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String provided = request.getHeader(HEADER);
        if (expectedToken.length == 0 || provided == null
                || !MessageDigest.isEqual(expectedToken, provided.getBytes(StandardCharsets.UTF_8))) {
            log.warn("Rejected internal call path={} tokenPresent={}", request.getRequestURI(), provided != null);
            Problems.write(response, objectMapper, HttpStatus.UNAUTHORIZED, "INVALID_INTERNAL_TOKEN",
                    "A valid X-Internal-Token header is required");
            return;
        }
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                INTERNAL_PRINCIPAL, null, AuthorityUtils.createAuthorityList(Permissions.INTERNAL_SERVICE)));
        chain.doFilter(request, response);
    }
}
