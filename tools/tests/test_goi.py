"""Gói biển báo và camera thấy trong ảnh, nạp riêng vào app."""

import sqlite3
import struct

import pytest

from gnavtools import goi


@pytest.fixture
def kho(tmp_path):
    path = tmp_path / "maps.sqlite"
    db = sqlite3.connect(path)
    db.executescript("""
        CREATE TABLE meta (key TEXT, value TEXT);
        CREATE TABLE point_full (lat REAL, lon REAL, kind TEXT, speed_kmh INTEGER, travel_deg INTEGER, confidence_level INTEGER, plate TEXT, name_vi TEXT, observed_on TEXT);
        CREATE TABLE confidence (id INTEGER, level INTEGER);
        CREATE TABLE camera (lat REAL, lon REAL, status TEXT, confidence_id INTEGER, observed_on TEXT);
        INSERT INTO meta VALUES ('schema_version', '2'), ('data_version', '2026-12-31');
        INSERT INTO confidence VALUES (1, 3), (2, 0), (3, 1);
        INSERT INTO point_full (lat, lon, kind, speed_kmh, travel_deg, confidence_level, plate) VALUES
            (21.0, 105.8, 'speed_limit', 60, 180, 3, NULL),
            (21.1, 105.8, 'no_left_turn', NULL, 359, 2, 'giờ 6:00–9:00'),
            (21.2, 105.8, 'speed_limit', 40, 90, 0, NULL),
            (21.3, 105.8, 'speed_limit', 40, NULL, 3, NULL),
            (21.4, 105.8, 'speed_limit', NULL, 90, 3, NULL),
            (21.6, 105.8, 'speed_limit', 5, 90, 3, NULL),
            (21.5, 105.8, 'pedestrian_crossing', NULL, 90, 3, NULL);
        INSERT INTO camera (lat, lon, status, confidence_id) VALUES (21.0, 105.9, 'not_listed', 1), (21.0, 105.7, 'maybe_not_camera', 2),
            (21.0, 105.6, 'enforced', 1), (21.0, 105.5, 'not_listed', 3);
    """)
    db.commit()
    db.close()
    return path


def test_chi_lay_bien_du_chac_co_chieu_va_dang_bao(kho):
    signs = goi.signs(sqlite3.connect(kho))
    assert signs == [(21_000_000, 105_800_000, goi.KINDS["speed_limit"], 60, 180, 0),
                     (21_100_000, 105_800_000, goi.KINDS["no_left_turn"], 0, 359, goi.PLATE)]


def test_chi_lay_camera_app_chua_co(kho):
    # Camera đã công bố thì app có sẵn; chỗ có thể không phải camera và chỗ chưa thấy trong ảnh thì bỏ.
    assert goi.cameras(sqlite3.connect(kho)) == [(21_000_000, 105_900_000)]


def test_bo_bien_va_camera_da_thao(kho, tmp_path):
    db = sqlite3.connect(kho)
    db.execute("UPDATE point_full SET name_vi = 'cấm rẽ trái', observed_on = '2024-01-01' WHERE kind = 'no_left_turn'")
    path = tmp_path / "da-go.csv"
    path.write_text("lat,lon,loai,den_ngay\n21.10005,105.8,cấm rẽ trái,2025-06-01\n21.0,105.9,camera cầu,2025-06-01\n", encoding="utf-8")
    gone = goi.read_gone(path)
    assert [s[2] for s in goi.signs(db, gone)] == [goi.KINDS["speed_limit"]]
    assert goi.cameras(db, gone) == []
    db.execute("UPDATE point_full SET observed_on = '2025-07-01' WHERE kind = 'no_left_turn'")  # thấy lại sau đó
    assert len(goi.signs(db, gone)) == 2
    assert goi.read_gone(tmp_path / "chua-co.csv") == {}


def test_ghi_dung_dinh_dang(kho, tmp_path):
    out = tmp_path / "goi.bin"
    goi.main([str(kho), "--out", str(out)])
    raw = out.read_bytes()
    assert raw[:6] == b"GNSG\x00\x01"
    n = struct.unpack_from(">H", raw, 6)[0]
    note = raw[8:8 + n].decode()
    assert "2026-12-31" in note and "Mapillary" in note and "OpenStreetMap" in note
    at = 8 + n
    assert struct.unpack_from(">I", raw, at)[0] == 2
    assert struct.unpack_from(">iiBBHB", raw, at + 4) == (21_000_000, 105_800_000, goi.KINDS["speed_limit"], 60, 180, 0)
    assert struct.unpack_from(">Iii", raw, at + 4 + 2 * 13) == (1, 21_000_000, 105_900_000)
    assert raw[at + 4 + 2 * 13 + 4 + 8:] == b"\0\0\0\0"  # không có giới hạn tốc độ


def test_kem_gioi_han_toc_do():
    raw = goi.pack("", [], [], [(21_000_000, 105_800_000, 21_010_000, 105_810_000, 7, 60, 0)])
    assert struct.unpack_from(">IiiiiHBB", raw, 16) == (1, 21_000_000, 105_800_000, 21_010_000, 105_810_000, 7, 60, 0)


def test_kho_khac_cau_truc_thi_dung(kho, tmp_path):
    with sqlite3.connect(kho) as db:
        db.execute("UPDATE meta SET value = '3' WHERE key = 'schema_version'")
    with pytest.raises(SystemExit):
        goi.main([str(kho), "--out", str(tmp_path / "goi.bin")])


def test_khong_ghi_vao_repo_cong_khai(kho):
    with pytest.raises(SystemExit):
        goi.main([str(kho), "--out", str(goi.REPO / "goi.bin")])
    assert not (goi.REPO / "goi.bin").exists()
