package com.gunasotrack.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * A simple fixed-window rate limit per client IP address (design D15): each rule allows a number of requests per
 * calendar minute; beyond that the client gets 429 Too Many Requests until the next minute starts.
 *
 * <p>Counters live in this server's memory, so with several instances each one counts separately, and a restart
 * resets them. That is enough to slow down ticket guessing and password guessing in a prototype.
 * Behind a proxy, the client IP comes from X-Forwarded-For via {@code server.forward-headers-strategy=framework},
 * whose filter runs before this one.
 */
public class RateLimitFilter extends OncePerRequestFilter {

    /** Above this many tracked clients, windows from earlier minutes are dropped. */
    private static final int CLEANUP_THRESHOLD = 10_000;

    private final List<Rule> rules;
    private final Clock clock;
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimitFilter(List<Rule> rules, Clock clock) {
        this.rules = List.copyOf(rules);
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        for (Rule rule : rules) {
            if (rule.appliesTo().test(request) && !allow(rule, request.getRemoteAddr())) {
                long secondsLeft = 60 - (clock.millis() / 1000) % 60;
                response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(secondsLeft));
                // Rendered by ErrorPageController: a ProblemDetail for /api, an error page otherwise.
                response.sendError(HttpStatus.TOO_MANY_REQUESTS.value());
                return;
            }
        }
        chain.doFilter(request, response);
    }

    private boolean allow(Rule rule, String ip) {
        long minute = clock.millis() / 60_000;
        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.values().removeIf(w -> w.minute() < minute);
        }
        Window window = windows.compute(rule.name() + '|' + ip, (key, current) ->
                current == null || current.minute() != minute ? new Window(minute, 1) : current.plusOne());
        return window.count() <= rule.perMinute();
    }

    /** The request path without the context path, for example /api/v1/public/track/GRV-2026-000001. */
    public static String pathOf(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }

    /** A named limit: {@code perMinute} requests per IP for requests matching {@code appliesTo}. */
    public record Rule(String name, int perMinute, Predicate<HttpServletRequest> appliesTo) {
    }

    private record Window(long minute, int count) {
        Window plusOne() {
            return new Window(minute, count + 1);
        }
    }
}
