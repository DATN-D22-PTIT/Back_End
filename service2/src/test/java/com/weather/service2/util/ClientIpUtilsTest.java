package com.weather.service2.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ClientIpUtilsTest {

    private static final List<String> TRUSTED = List.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1");

    @Test
    void ket_noi_truc_tiep_bo_qua_x_forwarded_for() {
        // Client tự gửi header giả: không được tin vì kết nối không đến từ proxy tin cậy.
        assertThat(ClientIpUtils.clientIp("203.0.113.7", "1.2.3.4", TRUSTED)).isEqualTo("203.0.113.7");
        assertThat(ClientIpUtils.clientIp("203.0.113.7", null, TRUSTED)).isEqualTo("203.0.113.7");
    }

    @Test
    void qua_proxy_tin_cay_lay_hop_cuoi() {
        // Client gửi "1.2.3.4", gateway nối địa chỉ thật nó thấy vào cuối.
        assertThat(ClientIpUtils.clientIp("127.0.0.1", "1.2.3.4, 198.51.100.9", TRUSTED)).isEqualTo("198.51.100.9");
        assertThat(ClientIpUtils.clientIp("0:0:0:0:0:0:0:1", "198.51.100.9", TRUSTED)).isEqualTo("198.51.100.9");
        assertThat(ClientIpUtils.clientIp("::1", " 10.0.0.1 ,198.51.100.10 , ", TRUSTED)).isEqualTo("198.51.100.10");
    }

    @Test
    void proxy_tin_cay_khong_co_header_dung_remote_addr() {
        assertThat(ClientIpUtils.clientIp("127.0.0.1", "  ", TRUSTED)).isEqualTo("127.0.0.1");
        assertThat(ClientIpUtils.clientIp("127.0.0.1", null, TRUSTED)).isEqualTo("127.0.0.1");
    }

    @Test
    void danh_sach_proxy_cau_hinh_duoc() {
        assertThat(ClientIpUtils.clientIp("10.0.0.5", "198.51.100.9", List.of("10.0.0.5"))).isEqualTo("198.51.100.9");
        assertThat(ClientIpUtils.clientIp("127.0.0.1", "198.51.100.9", List.of())).isEqualTo("127.0.0.1");
        assertThat(ClientIpUtils.clientIp(null, "198.51.100.9", TRUSTED)).isEqualTo(ClientIpUtils.UNKNOWN);
    }
}
