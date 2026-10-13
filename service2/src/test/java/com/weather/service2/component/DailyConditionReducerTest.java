package com.weather.service2.component;

import com.weather.commons.i18n.Messages;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticMessageSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DailyConditionReducerTest {

    private final DailyConditionReducer reducer =
            new DailyConditionReducer(new ConditionCatalog(new Messages(new StaticMessageSource())));

    @Test
    void chon_trang_thai_xuat_hien_nhieu_nhat() {
        assertThat(reducer.representative(List.of(0, 0, 61, 2))).isEqualTo(0);
    }

    @Test
    void hoa_thi_chon_trang_thai_nghiem_trong_hon() {
        assertThat(reducer.representative(List.of(0, 61))).isEqualTo(61);
        assertThat(reducer.representative(List.of(2, 3))).isEqualTo(3);
    }

    @Test
    void rong_tra_null() {
        assertThat(reducer.representative(List.of())).isNull();
        assertThat(reducer.representative(null)).isNull();
    }
}
