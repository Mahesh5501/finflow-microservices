package com.finflow.identity.common.web;

import com.finflow.common.observability.CorrelationIds;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Reads {@code X-Correlation-Id} (or generates one), puts it in the MDC as {@code correlationId}
 * and echoes it on the response. Runs before Spring Security so auth failures carry the id too.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class CorrelationIdFilter extends OncePerRequestFilter {

    public static final String HEADER = CorrelationIds.HEADER;
    public static final String MDC_KEY = CorrelationIds.MDC_KEY;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        String correlationId = CorrelationIds.sanitizeOrGenerate(request.getHeader(HEADER));
        CorrelationIds.set(correlationId);
        response.setHeader(HEADER, correlationId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            CorrelationIds.clear();
        }
    }

    /** Current request/job correlation id, or {@code null} outside a correlated context. */
    public static String current() {
        return CorrelationIds.current();
    }
}
