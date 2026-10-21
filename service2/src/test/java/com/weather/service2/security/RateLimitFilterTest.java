package com.weather.service2.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.weather.service2.config.AppProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Rate limit theo IP: bảng bộ đếm có giới hạn + hết hạn, IP lấy theo proxy tin cậy (không giả được bằng header). */
class RateLimitFilterTest {

    private final AppProperties props = new AppProperties();
    private final RequestMessages messages = mock(RequestMessages.class);
    private RateLimitFilter filter;

    @BeforeEach
    void setUp() {
        when(messages.get(any(), anyString())).thenReturn("too many");
        props.getSecurity().getRateLimit().setRequestsPerSecond(2);
        filter = new RateLimitFilter(props, messages, new ObjectMapper().findAndRegisterModules());
    }

    private int call(String remoteAddr, String forwardedFor) throws Exception {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/forecast/hourly");
        req.setRemoteAddr(remoteAddr);
        if (forwardedFor != null) {
            req.addHeader("X-Forwarded-For", forwardedFor);
        }
        MockHttpServletResponse res = new MockHttpServletResponse();
        filter.doFilter(req, res, new MockFilterChain());
        return res.getStatus();
    }

    @Test
    void bang_bo_dem_khong_vuot_max_clients() {
        props.getSecurity().getRateLimit().setMaxClients(3);
        long now = 1_000_000L;
        for (int i = 0; i < 50; i++) {
            filter.limiterFor("198.51.100." + i, now + i);
        }
        assertThat(filter.trackedClients()).isEqualTo(3);
    }

    @Test
    void ip_ranh_qua_idle_ttl_bi_bo() {
        props.getSecurity().getRateLimit().setClientIdleTtl(Duration.ofSeconds(1));
        long t0 = 5_000_000L;
        filter.limiterFor("a", t0);
        filter.limiterFor("b", t0 + 500);
        filter.limiterFor("c", t0 + 1_200);
        // Lúc t0 + 1600: "a" rảnh 1,6 s (bỏ), "b" rảnh 1,1 s (bỏ), "c" vừa truy cập.
        filter.limiterFor("c", t0 + 1_600);
        assertThat(filter.trackedClients()).isEqualTo(1);
    }

    @Test
    void qua_proxy_tin_cay_dem_theo_hop_cuoi_x_forwarded_for() throws Exception {
        assertThat(call("127.0.0.1", "9.9.9.9")).isEqualTo(200);
        assertThat(call("127.0.0.1", "9.9.9.9")).isEqualTo(200);
        assertThat(call("127.0.0.1", "9.9.9.9")).isEqualTo(429);
        // Client khác sau cùng proxy không bị ảnh hưởng.
        assertThat(call("127.0.0.1", "1.1.1.1, 8.8.8.8")).isEqualTo(200);
    }

    @Test
    void ket_noi_truc_tiep_doi_header_khong_lach_duoc() throws Exception {
        assertThat(call("203.0.113.7", "1.0.0.1")).isEqualTo(200);
        assertThat(call("203.0.113.7", "1.0.0.2")).isEqualTo(200);
        assertThat(call("203.0.113.7", "1.0.0.3")).isEqualTo(429);
    }

    @Test
    void endpoint_khong_gioi_han_va_tat_rate_limit() throws Exception {
        MockHttpServletResponse res = new MockHttpServletResponse();
        for (int i = 0; i < 5; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/internal/jobs");
            req.setRemoteAddr("203.0.113.8");
            res = new MockHttpServletResponse();
            filter.doFilter(req, res, new MockFilterChain());
        }
        assertThat(res.getStatus()).isEqualTo(200);
        assertThat(filter.trackedClients()).isZero();
    }
}
