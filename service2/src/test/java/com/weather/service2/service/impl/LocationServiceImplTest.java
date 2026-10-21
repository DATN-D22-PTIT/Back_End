package com.weather.service2.service.impl;

import com.weather.service2.cache.GeoCache;
import com.weather.service2.component.AdminLookup;
import com.weather.service2.config.AppProperties;
import com.weather.service2.dto.response.RecentLocationItem;
import com.weather.service2.mapper.LocationMapper;
import com.weather.service2.model.AdministrativeBoundary;
import com.weather.service2.model.UserSearchHistory;
import com.weather.service2.repository.AdministrativeBoundaryRepository;
import com.weather.service2.repository.UserPreferenceRepository;
import com.weather.service2.repository.UserSearchHistoryRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.mongodb.core.geo.GeoJsonPoint;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** UC2.2: danh sách gần đây tra tên địa điểm bằng MỘT truy vấn (không N+1), kết quả giữ nguyên thứ tự lịch sử. */
class LocationServiceImplTest {

    private final AdministrativeBoundaryRepository boundaries = mock(AdministrativeBoundaryRepository.class);
    private final UserSearchHistoryRepository histories = mock(UserSearchHistoryRepository.class);
    private final LocationServiceImpl service = new LocationServiceImpl(mock(AdminLookup.class), boundaries,
            mock(UserPreferenceRepository.class), histories, new LocationMapper(), mock(GeoCache.class), new AppProperties());

    @Test
    @SuppressWarnings("unchecked")
    void recent_mot_truy_van_cho_moi_dia_diem() {
        Instant t = Instant.parse("2026-10-20T03:00:00Z");
        when(histories.findRecent(anyString(), anyInt())).thenReturn(List.of(
                UserSearchHistory.builder().regionCode("00004").query("ba dinh").placeName("Phường Ba Đình").searchedAt(t).build(),
                UserSearchHistory.builder().regionCode("01").query("Thành phố Hà Nội").placeName("Thành phố Hà Nội")
                        .searchedAt(t.minusSeconds(60)).build(),
                UserSearchHistory.builder().regionCode("99999").query("cu").placeName("Xã Đã Sáp Nhập")
                        .location(new GeoJsonPoint(105.0, 20.0)).searchedAt(t.minusSeconds(120)).build()));
        when(boundaries.findDetailsByIds(any())).thenReturn(List.of(
                AdministrativeBoundary.builder().id("01").name("Hà Nội").fullName("Thành phố Hà Nội").level("PROVINCE")
                        .centroid(new GeoJsonPoint(105.6, 21.0)).build(),
                AdministrativeBoundary.builder().id("00004").name("Ba Đình").fullName("Phường Ba Đình").level("COMMUNE")
                        .parentCode("01").centroid(new GeoJsonPoint(105.84, 21.03)).build()));

        List<RecentLocationItem> items = service.recent("u1");

        ArgumentCaptor<Collection<String>> ids = ArgumentCaptor.forClass(Collection.class);
        verify(boundaries, times(1)).findDetailsByIds(ids.capture());
        verify(boundaries, never()).findDetailById(anyString());
        assertThat(ids.getValue()).containsExactlyInAnyOrder("00004", "01", "99999");
        assertThat(items).extracting(RecentLocationItem::locationId).containsExactly("00004", "01", "99999");
        assertThat(items.get(0).name()).isEqualTo("Ba Đình");
        assertThat(items.get(0).parentId()).isEqualTo("01");
        assertThat(items.get(0).query()).isEqualTo("ba dinh");
        // Địa điểm không còn trong ranh giới: dùng tên + toạ độ đã lưu.
        assertThat(items.get(2).name()).isEqualTo("Xã Đã Sáp Nhập");
        assertThat(items.get(2).lat()).isEqualTo(20.0);
    }

    @Test
    void recent_rong_khong_truy_van_ranh_gioi() {
        when(histories.findRecent(anyString(), anyInt())).thenReturn(List.of());
        assertThat(service.recent("u1")).isEmpty();
        verify(boundaries, never()).findDetailsByIds(any());
    }
}
