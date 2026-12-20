package com.gunasotrack.config;

import com.gunasotrack.security.RateLimitFilter;
import com.gunasotrack.security.RateLimitFilter.Rule;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;
import java.util.List;

@Configuration
public class WebConfig {

    /**
     * Runs after Spring's forwarded-header filter (so the real client IP is known) and before Spring Security
     * (so refused sign-in attempts never reach the password check).
     */
    @Bean
    public FilterRegistrationBean<RateLimitFilter> rateLimitFilter(
            @Value("${app.rate-limit.track-per-minute}") int trackPerMinute,
            @Value("${app.rate-limit.login-per-minute}") int loginPerMinute,
            Clock clock) {
        List<Rule> rules = List.of(
                new Rule("track", trackPerMinute, request -> {
                    String path = RateLimitFilter.pathOf(request);
                    return path.equals("/track") || path.startsWith("/track/")
                            || path.startsWith("/api/v1/public/track/");
                }),
                new Rule("login", loginPerMinute, request ->
                        "POST".equals(request.getMethod()) && "/login".equals(RateLimitFilter.pathOf(request))));
        FilterRegistrationBean<RateLimitFilter> registration =
                new FilterRegistrationBean<>(new RateLimitFilter(rules, clock));
        registration.setOrder(-150);   // Spring Security's filter chain is at -100
        return registration;
    }
}
