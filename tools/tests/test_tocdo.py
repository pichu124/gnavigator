"""Giới hạn suy từ biển: chỉ giữa hai biển cùng số đã xem ảnh, trên đường thường."""

import csv
import sqlite3

import pytest

from gnavtools.tocdo import Network, Sign, Way, fills, read_signs, rows

LAT = 21_000_000


def way(x0, x1, name="Đường A", cls=6, limits=(0,) * 6, flags=0, layer=0, lat=LAT):
    """Đường chạy về phía đông, từ x0 tới x1 (mét); 1 m kinh độ ở đây khoảng 9,62e-6 độ."""
    e = lambda m: 105_000_000 + round(m * 9.6215)
    return Way(name, flags, layer, cls, tuple(limits), [(lat, e(x0)), (lat, e((x0 + x1) / 2)), (lat, e(x1))], abs(x1 - x0))


def sign(x, kmh=60, travel=90, reviewed=True, off=-4):
    return Sign((LAT + off * 9) / 1e6, 105 + x * 9.6215 / 1e6, kmh, travel, reviewed)


def got(ways, signs, override=frozenset()):
    net = Network(ways)
    use, todo = fills(net, signs, set(override))
    return {(w, d): f.kmh for (w, d), f in use.items()}, todo


def test_dien_giua_hai_bien_cung_so_chi_chieu_do():
    assert got([way(0, 1000)], [sign(100), sign(900)]) == ({(0, 1): 60}, [])
    assert got([way(0, 1000)], [sign(100, travel=270), sign(900, travel=270)]) == ({(0, -1): 60}, [])


def test_di_tiep_qua_duong_ke():
    ways = [way(0, 1000), way(1000, 1800), way(1800, 2800)]
    assert got(ways, [sign(200), sign(2700)])[0] == {(0, 1): 60, (1, 1): 60, (2, 1): 60}


def test_noi_vao_giua_duong_ke():
    # Đường 0 tới 500 nối vào đúng điểm giữa (500) của đường 1: chỉ tính nửa sau, chưa đủ 60% nên không điền đường 1.
    ways = [way(0, 500, cls=8), way(0, 1000)]
    ways[0].points = [(LAT - 900, ways[0].points[0][1]), (LAT - 450, ways[0].points[1][1]), ways[1].points[1]]
    net = Network(ways)
    assert net.onward((0, 1))[:2] == (1, 1)
    assert net.onward((0, 1))[2] == pytest.approx(500, rel=0.01)


def test_mot_bien_hoac_khac_so_hoac_qua_xa_thi_khong():
    assert got([way(0, 1000)], [sign(100)])[0] == {}
    assert got([way(0, 1000)], [sign(100), sign(900, 40)])[0] == {}
    assert got([way(0, 5000)], [sign(100), sign(4900)])[0] == {}


def test_chi_phu_mot_phan_nho_cua_duong_thi_khong():
    assert got([way(0, 1000)], [sign(100), sign(300)])[0] == {}


def test_cao_toc_nhanh_noi_va_duong_song_song_thi_khong():
    two = [sign(100), sign(900)]
    assert got([way(0, 1000, cls=0)], two)[0] == {}
    assert got([way(0, 1000, cls=7)], two)[0] == {}
    assert got([way(0, 1000, name="Đường cao tốc B", cls=2)], two)[0] == {}
    # Đường trên cao chạy sát bên: không biết biển của đường nào.
    assert got([way(0, 1000), way(0, 1000, "Vành đai", cls=2, layer=1, lat=LAT + 150)], two)[0] == {}


def test_co_so_cua_ban_do_thi_giu_tru_khi_cho_phep_de():
    has = [way(0, 1000, limits=(50, 50, 50, 50, 2, 2))]
    two = [sign(100), sign(900)]
    assert got(has, two)[0] == {}
    assert got(has, two, {("Đường A", 60, 50)})[0] == {(0, 1): 60}
    # Mức mặc định theo luật (độ tin cậy 1) thì biển thắng.
    assert got([way(0, 1000, limits=(50, 50, 50, 50, 1, 1))], two)[0] == {(0, 1): 60}


def test_bien_chua_xem_anh_thi_cho_soat():
    late = sign(900, reviewed=False)
    assert got([way(0, 1000)], [sign(100), late]) == ({}, [late])


def test_dong_cho_goi():
    net = Network([way(0, 1000)])
    use, _ = fills(net, [sign(100, travel=270), sign(900, travel=270)], set())
    p = net.ways[0].points
    assert rows(net, use) == [(*p[0], *p[-1], 3, 0, 60)]


def test_bien_trai_so_ban_do_thi_phai_co_nguoi_quyet():
    ways, signs = [way(0, 1000, limits=(80, 80, 80, 80, 2, 2))], [sign(100), sign(900)]
    use, todo = got(ways, signs)
    assert use == {} and len(todo) == 2, "biển đã xem ảnh rồi vẫn phải hỏi, không lặng lẽ giữ 80"
    assert got(ways, signs, {("Đường A", 60, 80)}) == ({(0, 1): 60}, [])


def test_doc_ket_qua_soat(tmp_path):
    db = sqlite3.connect(":memory:")
    db.executescript("""
        CREATE TABLE point_full (lat REAL, lon REAL, kind TEXT, speed_kmh INTEGER, travel_deg INTEGER, confidence_level INTEGER, plate TEXT);
        INSERT INTO point_full VALUES (21.0, 105.0, 'speed_limit', 60, 90, 3, NULL), (21.1, 105.0, 'speed_limit', 50, 90, 3, NULL),
            (21.2, 105.0, 'speed_limit', 40, 90, 3, NULL), (21.3, 105.0, 'speed_limit', 40, 90, 3, 'xe tải'), (21.4, 105.0, 'speed_limit', 5, 90, 3, NULL);
    """)
    path = tmp_path / "s.csv"
    with path.open("w", encoding="utf-8", newline="") as f:
        csv.writer(f).writerows([["lat", "lon", "kmh", "ket_qua", "ly_do"], [21.0, 105.0, 60, "dùng", ""], [21.1, 105.0, 50, "bỏ", "chỉ xe tải"]])
    assert [(s.kmh, s.reviewed) for s in read_signs(db, path)] == [(60, True), (40, False)]
