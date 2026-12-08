"""Hiệu chỉnh tham số OI (training.calibrate_analysis): công thức LOO, khớp tương quan, khôi phục tham số đã biết."""

from __future__ import annotations

import json

import numpy as np
import pytest

from training import calibrate_analysis as cal

from models_impl.emulator_core import PointSampler, haversine_km  # isort: skip

RNG = np.random.default_rng(7)
LAT = RNG.uniform(9.0, 23.0, 25)
LON = RNG.uniform(103.0, 109.0, 25)
DIST = haversine_km(LAT[:, None], LON[:, None], LAT[None, :], LON[None, :])


def test_loo_closed_form_matches_direct_solve():
    d = RNG.normal(size=(50, len(LAT)))
    closed = cal.loo_residuals(d, DIST, 300.0, 0.1)
    direct = cal.loo_residuals_direct(d, DIST, 300.0, 0.1)
    assert np.allclose(closed, direct, atol=1e-8)


def test_fit_recovers_length_and_intercept():
    r = np.linspace(20, 1500, 300)
    rho = 0.9 * np.exp(-r ** 2 / (2 * 400.0 ** 2))
    fit = cal.fit_gaussian_correlation(r, rho)
    assert fit["lengthScaleKm"] == pytest.approx(400.0, abs=10)
    assert fit["intercept"] == pytest.approx(0.9, abs=0.01)
    assert fit["noise"] == pytest.approx(0.1 / 0.9, abs=0.02)


def test_calibrate_recovers_known_parameters():
    """Dị thường sinh từ quá trình Gauss L = 350 km, noise = 0.1, cộng chu kỳ năm / ngày -> phương pháp tìm lại gần đúng."""
    times = np.arange(np.datetime64("2018-01-01T00:00:00"), np.datetime64("2021-01-01T00:00:00"),
                      np.timedelta64(6, "h")).astype("datetime64[s]")
    k = cal.gaussian_kernel(DIST, 350.0) + 0.1 * np.eye(len(LAT))
    chol = np.linalg.cholesky(k)
    anomaly = (chol @ RNG.normal(size=(len(LAT), len(times)))).T * 2.0
    doy = (times - times.astype("datetime64[Y]")).astype(np.float64) / 86400.0
    hod = (times - times.astype("datetime64[D]")).astype(np.float64) / 3600.0
    seasonal = 25 + 5 * np.sin(2 * np.pi * doy / 365.25)[:, None] + 3 * np.cos(2 * np.pi * hod / 24)[:, None] - 0.3 * LAT
    values = (seasonal + anomaly)[:, None, :]
    split = {"train": ["2018-01-01T00:00:00", "2019-06-30T18:00:00"],
             "val": ["2019-07-01T00:00:00", "2020-06-30T18:00:00"],
             "test": ["2020-07-01T00:00:00", "2020-12-31T18:00:00"]}
    result = cal.calibrate(times, values, ["t2m"], LAT, LON, split, 4, -0.25,
                           lengths=tuple(range(100, 800, 50)), noises=(0.01, 0.03, 0.1, 0.3, 1.0))
    p = result["variables"]["t2m"]
    assert 250 <= p["hollingsworthLonnberg"]["lengthScaleKm"] <= 450
    assert 250 <= p["chosen"]["lengthScaleKm"] <= 450
    assert p["chosen"]["noise"] in (0.03, 0.1, 0.3)
    assert 0.03 <= p["desroziers"]["ratio"] <= 0.3
    val = p["looRmse"]["val"]
    assert val["chosen"] <= val["current"] and val["chosen"] < val["climatology"]
    m = result["manifest"]
    assert m["analysis"]["byVariable"]["t2m"] == p["chosen"]
    assert m["simulation"]["perturbationRadiusFromArea"] is True
    assert m["simulation"]["perturbationLengthScaleKmByParam"]["temperature"] == p["hollingsworthLonnberg"]["lengthScaleKm"]
    assert m["simulation"]["perturbationBlendKm"] == pytest.approx(27.8, abs=0.1)


def test_point_series_matches_sampler():
    lat = np.linspace(25, 5, 21)
    lon = np.linspace(100, 120, 21)
    data = RNG.normal(size=(6, 3, 21, 21)).astype(np.float32)
    sampler = PointSampler(lat, lon, np.array([21.03, 10.77]), np.array([105.85, 106.7]))
    got = cal.point_series(data, [0, 2], sampler, np.array([1, 4]), chunk=1)
    want = np.stack([sampler.sample(data[t][[0, 2]]) for t in (1, 4)])
    assert np.allclose(got, want, atol=1e-5)


def test_apply_manifest_merges_sections(tmp_path):
    path = tmp_path / "model.json"
    path.write_text(json.dumps({"name": "x", "analysis": {"lengthScaleKm": 250, "noise": 0.1, "other": 1}}),
                    encoding="utf-8")
    calibration = {"manifest": {"analysis": {"lengthScaleKm": 300.0, "noise": 0.05, "byVariable": {"t2m": {}}},
                                "simulation": {"perturbationRadiusFromArea": True}}}
    out = cal.apply_manifest(path, calibration)
    assert out["name"] == "x" and out["analysis"]["other"] == 1 and out["analysis"]["lengthScaleKm"] == 300.0
    assert json.loads(path.read_text(encoding="utf-8"))["simulation"]["perturbationRadiusFromArea"] is True
