package com.example.webcontainersfx;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe storage for cookies organized by session ID and domain.
 * This allows each browser tab (with unique session ID) to maintain isolated cookies.
 */
public class SessionCookieStore {
    private static final Logger log = LoggerFactory.getLogger(SessionCookieStore.class);

    // sessionId -> domain -> cookie map (name -> value)
    private final Map<String, Map<String, Map<String, String>>> sessionCookies = new ConcurrentHashMap<>();

    /**
     * Store a cookie for a specific session and domain.
     */
    public synchronized void storeCookie(String sessionId, String domain, String cookieName, String cookieValue) {
        sessionCookies
            .computeIfAbsent(sessionId, k -> new ConcurrentHashMap<>())
            .computeIfAbsent(domain, k -> new ConcurrentHashMap<>())
            .put(cookieName, cookieValue);

        log.info("Session [{}] stored cookie: {}={} for domain: {}",
            sessionId.substring(0, Math.min(8, sessionId.length())), cookieName, cookieValue, domain);
    }

    /**
     * Get all cookies for a specific session and domain as a Cookie header value.
     */
    public synchronized String getCookieHeader(String sessionId, String domain) {
        Map<String, Map<String, String>> domainCookies = sessionCookies.get(sessionId);
        if (domainCookies == null) {
            log.debug("No cookies found for session: {}", sessionId.substring(0, Math.min(8, sessionId.length())));
            return null;
        }

        Map<String, String> cookies = domainCookies.get(domain);
        if (cookies == null || cookies.isEmpty()) {
            log.debug("No cookies found for session: {} domain: {}",
                sessionId.substring(0, Math.min(8, sessionId.length())), domain);
            return null;
        }

        StringBuilder cookieHeader = new StringBuilder();
        for (Map.Entry<String, String> entry : cookies.entrySet()) {
            if (cookieHeader.length() > 0) {
                cookieHeader.append("; ");
            }
            cookieHeader.append(entry.getKey()).append("=").append(entry.getValue());
        }

        String result = cookieHeader.toString();
        log.info("Session [{}] injected {} cookies for domain: {} -> {}",
            sessionId.substring(0, Math.min(8, sessionId.length())), cookies.size(), domain, result);

        return result;
    }

    /**
     * Parse Set-Cookie header and store cookies for a session.
     */
    public synchronized void parseAndStoreSetCookie(String sessionId, String domain, String setCookieHeader) {
        if (setCookieHeader == null || setCookieHeader.trim().isEmpty()) {
            return;
        }

        // Parse Set-Cookie header (simplified - handles basic cases)
        // Format: name=value; Path=/; Domain=.example.com; ...
        String[] parts = setCookieHeader.split(";");
        if (parts.length == 0) {
            return;
        }

        String[] nameValue = parts[0].trim().split("=", 2);
        if (nameValue.length == 2) {
            String cookieName = nameValue[0].trim();
            String cookieValue = nameValue.length > 1 ? nameValue[1].trim() : "";
            storeCookie(sessionId, domain, cookieName, cookieValue);
        }
    }

    /**
     * Clear all cookies for a specific session.
     */
    public synchronized void clearSession(String sessionId) {
        sessionCookies.remove(sessionId);
        log.info("Cleared all cookies for session: {}", sessionId.substring(0, Math.min(8, sessionId.length())));
    }

    /**
     * Get statistics for debugging.
     */
    public synchronized Map<String, Integer> getStats() {
        Map<String, Integer> stats = new HashMap<>();
        stats.put("sessions", sessionCookies.size());

        int totalCookies = 0;
        for (Map<String, Map<String, String>> domainCookies : sessionCookies.values()) {
            for (Map<String, String> cookies : domainCookies.values()) {
                totalCookies += cookies.size();
            }
        }
        stats.put("totalCookies", totalCookies);

        return stats;
    }
}
