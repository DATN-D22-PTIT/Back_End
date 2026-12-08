"""Phần lõi numpy của emulator (không cần torch): nội suy, trải điều chỉnh, ẩm độ, chuỗi giờ, chuẩn hóa."""

from __future__ import annotations

import warnings
from datetime import datetime, timezone

import numpy as np
import pytest

from models_impl import emulator_core as core

LAT = np.linspace(25, 5, 41)   # 0.5°, giảm dần như ERA5
LON = np.linspace(100, 120, 41)


def test_point_sampler_bilinear_and_outside():
    field = LAT[:, None] * 10 + LON[None, :]          # tuyến tính -> nội suy song tuyến chính xác
    sampler = core.PointSampler(LAT, LON, np.array([21.03, 10.0]), np.array([105.85, 106.7]))
    assert np.allclose(sampler.sample(field), [21.03 * 10 + 105.85, 10.0 * 10 + 106.7], atol=1e-4)
    assert not sampler.outside.any()
    assert core.PointSampler(LAT, LON, np.array([30.0]), np.array([105.0])).outside.all()


def test_gaussian_analysis_fits_points_and_decays():
    lat, lon = np.array([21.0, 16.0]), np.array([105.8, 108.2])
    innov = np.array([[3.0, -2.0]])
    field = core.gaussian_analysis(LAT, LON, lat, lon, innov, length_km=250, noise=1e-4)
    at_points = core.PointSampler(LAT, LON, lat, lon).sample(field[0])
    assert np.allclose(at_points, [3.0, -2.0], atol=0.15)
    far = core.PointSampler(LAT, LON, np.array([6.0]), np.array([119.0])).sample(field[0])
    assert abs(far[0]) < 0.01
    # Biến không có quan trắc (NaN) -> dị thường 0.
    assert np.all(core.gaussian_analysis(LAT, LON, lat, lon, np.full((1, 2), np.nan), 250, 0.1) == 0)


def test_spread_point_values_full_inside_radius_and_no_blend_between_neighbours():
    lat, lon = np.array([21.0, 20.2]), np.array([105.8, 106.0])   # hai tỉnh cách ~90 km
    values = np.array([[2.0, 4.0]])
    field = core.spread_point_values(LAT, LON, lat, lon, values, radius_km=50, decay_km=150, blend_km=30)
    at = core.PointSampler(LAT, LON, lat, lon).sample(field[0])
    assert at[0] == pytest.approx(2.0, abs=0.25) and at[1] == pytest.approx(4.0, abs=0.25)
    far = core.PointSampler(LAT, LON, np.array([8.0]), np.array([118.0])).sample(field[0])
    assert abs(far[0]) < 1e-3


def test_gaussian_analysis_length_and_noise_per_channel():
    lat, lon = np.array([21.0]), np.array([105.8])
    innov = np.array([[1.0], [1.0]])
    field = core.gaussian_analysis(LAT, LON, lat, lon, innov, length_km=[100, 400], noise=[1e-4, 1.0])
    # Kênh 0 khớp điểm (noise nhỏ); kênh 1 noise = 1 -> chỉ khớp một nửa.
    at = core.PointSampler(LAT, LON, lat, lon).sample(field)[:, 0]
    assert at[0] == pytest.approx(1.0, abs=0.05) and at[1] == pytest.approx(0.5, abs=0.05)
    # Cách ~300 km: L = 100 km gần như tắt hẳn, L = 400 km còn đáng kể.
    away = core.PointSampler(LAT, LON, np.array([18.3]), np.array([105.8])).sample(field)[:, 0]
    assert abs(away[0]) < 0.02 and away[1] > 0.3
    # Một số chung vẫn dùng được; sai số lượng giá trị -> lỗi.
    single = core.gaussian_analysis(LAT, LON, lat, lon, innov, 250, 0.1)
    assert np.allclose(single[0], single[1])
    with pytest.raises(ValueError):
        core.gaussian_analysis(LAT, LON, lat, lon, innov, length_km=[100, 200, 300], noise=0.1)


def test_spread_point_values_radius_per_point_and_decay_per_row():
    lat, lon = np.array([21.0, 12.0]), np.array([105.8, 108.0])   # hai điểm cách xa nhau
    values = np.array([[1.0, 1.0], [1.0, 1.0]])
    field = core.spread_point_values(LAT, LON, lat, lon, values, radius_km=[150, 20], decay_km=[50, 300], blend_km=30)
    # Cách mỗi điểm ~100 km về phía nam: trong bán kính 150 km của điểm 0 -> đủ giá trị; ngoài bán kính 20 km của điểm 1.
    probe = core.PointSampler(LAT, LON, np.array([20.1, 11.1]), np.array([105.8, 108.0]))
    at = probe.sample(field)
    assert at[0, 0] == pytest.approx(1.0, abs=1e-3) and at[1, 0] == pytest.approx(1.0, abs=1e-3)
    assert at[0, 1] < at[1, 1] < 1.0   # hàng 0 tắt dần nhanh hơn (decay 50 km so với 300 km)


def test_humidity_round_trip_and_perturbation_keeps_rh():
    t = np.array([30.0, 15.0])
    td = core.dewpoint(t, np.array([70.0, 95.0]))
    assert np.allclose(core.relative_humidity(t, td), [70.0, 95.0], atol=1e-6)
    state = {"t2m": t, "d2m": td, "u10": np.array([3.0, 0.0]), "v10": np.array([4.0, 1.0]),
             "msl": np.array([1010.0, 1012.0]), "tp": np.array([1.0, 0.0]), "tcc": np.array([95.0, 10.0])}
    out = core.apply_metric_perturbation(state, {"temperature": np.full(2, 2.0), "windSpeed": np.full(2, 50.0),
                                                 "precipitation": np.full(2, -100.0), "cloudCover": np.full(2, 10.0)})
    m = core.metrics_from_state(out)
    assert np.allclose(m["temp"], [32.0, 17.0])
    assert np.allclose(m["humidity"], [70.0, 95.0], atol=1e-4)      # tăng nhiệt giữ RH
    assert np.allclose(m["windSpeed"], [7.5, 1.5])
    assert np.allclose(m["precipitation"], 0.0)
    assert np.allclose(m["cloudCover"], [100.0, 20.0])
    out2 = core.apply_metric_perturbation(state, {"humidity": np.full(2, -10.0)})
    assert np.allclose(core.metrics_from_state(out2)["humidity"], [60.0, 85.0], atol=1e-4)


def test_series_value_exact_interp_mean_and_gap():
    times = core.to_datetime64(["2026-10-20T00:00:00Z", "2026-10-20T01:00:00Z", "2026-10-20T02:00:00Z",
                                "2026-10-20T06:00:00Z"])
    values = np.array([1.0, 2.0, np.nan, 6.0])
    at = core.to_datetime64(["2026-10-20T01:00:00Z"])[0]
    assert core.series_value(times, values, at) == 2.0
    mid = core.to_datetime64(["2026-10-20T03:00:00Z"])[0]
    assert core.series_value(times, values, mid) == pytest.approx(3.6)     # nội suy 01h (2) -> 06h (6)
    assert core.series_value(times, values, core.to_datetime64(["2026-10-20T06:00:00Z"])[0],
                             mean_window_hours=6) == pytest.approx((2.0 + 6.0) / 2)
    assert np.isnan(core.series_value(times, values, core.to_datetime64(["2026-10-21T00:00:00Z"])[0]))


def test_normalizer_round_trip_without_overflow():
    specs = [core.VariableSpec("msl", 1010, 5, 1), core.VariableSpec("tp", 0.2, 0.5, 0.3, transform="log1p", min=0.0),
             core.VariableSpec("tcc", 50, 30, 10, min=0.0, max=100.0)]
    norm = core.Normalizer(specs)
    phys = np.stack([np.full((2, 3), 1010.0), np.array([[0.0, 1.0, 5.0], [0.5, 0.0, 2.0]]), np.full((2, 3), 120.0)])
    with warnings.catch_warnings():
        warnings.simplefilter("error")
        back = norm.decode(norm.encode(phys[None]))[0]
    assert np.allclose(back[0], 1010.0) and np.allclose(back[1], phys[1], atol=1e-5)
    assert np.allclose(back[2], 100.0)   # giới hạn max của tcc


def test_time_features_and_slots():
    feats = core.time_features([datetime(2026, 1, 1, tzinfo=timezone.utc), "2026-07-02T12:00:00Z"])
    assert feats.shape == (2, 4)
    assert np.allclose(feats[0], [0, 1, 0, 1], atol=1e-6)
    month, slot = core.climatology_slot(["2026-03-05T05:00:00Z", "2026-12-31T12:00:00Z"])
    assert month.tolist() == [2, 11] and slot.tolist() == [1, 2]
