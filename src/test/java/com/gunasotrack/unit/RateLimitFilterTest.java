package com.gunasotrack.unit;

import com.gunasotrack.security.RateLimitFilter;
import com.gunasotrack.security.RateLimitFilter.Rule;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RateLimitFilterTest {

    /** A clock the test can move forward. */
    private static final class TestClock extends Clock {
        Instant now = Instant.parse("2026-12-20T05:00:10Z");
        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    private final TestClock clock = new TestClock();
    private final RateLimitFilter filter = new RateLimitFilter(List.of(
            new Rule("track", 3, r -> r.getRequestURI().startsWith("/api/v1/public/track/"))), clock);

    private int call(String uri, String ip) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", uri);
        request.setRemoteAddr(ip);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = new MockFilterChain();
        filter.doFilter(request, response, chain);
        return response.getStatus();
    }

    @Test
    void allowsTheLimitThenRefusesWith429UntilTheNextMinute() throws Exception {
        for (int i = 0; i < 3; i++) {
            assertThat(call("/api/v1/public/track/GRV-2026-000001", "10.0.0.1")).isEqualTo(200);
        }
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/public/track/GRV-2026-000001");
        request.setRemoteAddr("10.0.0.1");
        MockHttpServletResponse refused = new MockHttpServletResponse();
        filter.doFilter(request, refused, new MockFilterChain());
        assertThat(refused.getStatus()).isEqualTo(429);
        assertThat(refused.getHeader("Retry-After")).isEqualTo("50");   // 10 s into the minute

        clock.now = clock.now.plusSeconds(50);   // the next minute
        assertThat(call("/api/v1/public/track/GRV-2026-000001", "10.0.0.1")).isEqualTo(200);
    }

    @Test
    void eachAddressHasItsOwnCount() throws Exception {
        for (int i = 0; i < 3; i++) {
            call("/api/v1/public/track/x", "10.0.0.1");
        }
        assertThat(call("/api/v1/public/track/x", "10.0.0.1")).isEqualTo(429);
        assertThat(call("/api/v1/public/track/x", "10.0.0.2")).isEqualTo(200);
    }

    @Test
    void otherPathsAreNotCounted() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertThat(call("/api/v1/public/categories", "10.0.0.1")).isEqualTo(200);
        }
    }
}
