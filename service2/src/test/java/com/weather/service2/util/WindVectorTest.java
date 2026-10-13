package com.weather.service2.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class WindVectorTest {

    @Test
    void trung_binh_vector_qua_ranh_gioi_360() {
        assertThat(WindVector.averageDirection(List.of(350.0, 10.0))).isCloseTo(0.0, org.assertj.core.data.Offset.offset(0.001));
    }

    @Test
    void giu_nguyen_khi_cung_huong() {
        assertThat(WindVector.averageDirection(List.of(90.0, 90.0))).isCloseTo(90.0, org.assertj.core.data.Offset.offset(0.001));
    }

    @Test
    void rong_tra_null() {
        assertThat(WindVector.averageDirection(List.of())).isNull();
        assertThat(WindVector.averageDirection(null)).isNull();
    }
}
