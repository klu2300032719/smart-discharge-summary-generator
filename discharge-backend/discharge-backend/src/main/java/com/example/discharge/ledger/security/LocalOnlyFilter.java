package com.example.discharge.ledger.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.InetAddress;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Defence in depth for the development-only identification: /api/v2 requests that do not come
 * from the loopback interface are rejected (the server itself also binds to 127.0.0.1).
 */
@Component
public class LocalOnlyFilter extends OncePerRequestFilter {

    private final boolean localOnly;

    public LocalOnlyFilter(@Value("${app.security.local-only:true}") boolean localOnly) {
        this.localOnly = localOnly;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !localOnly || !request.getRequestURI().startsWith("/api/v2");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        if (!isLoopback(request.getRemoteAddr())) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":\"LOCAL_ONLY\",\"message\":\"The ledger API accepts local requests only.\"}");
            return;
        }
        chain.doFilter(request, response);
    }

    static boolean isLoopback(String remoteAddr) {
        try {
            return remoteAddr != null && InetAddress.getByName(remoteAddr).isLoopbackAddress();
        } catch (Exception e) {
            return false;
        }
    }
}
