import csv

from gnavtools import roadsdb, vnroad

CAMERAS = """# ghi chú
kind\tlat\tlon\theading\tlimit\tsource\tname\tsince
trafficCamera\t21.10000\t105.80000\t\t\thanoi-2/7\tNút dự kiến\t2026-04
redLightCamera\t21.27236\t106.20358\t\t\tbacgiang-1/1\tNgã ba Hùng Vương - Huyền Quang, Bắc Ninh (Bắc Giang cũ) (red light)\t2025-01
speedCamera\t20.69646\t106.05755\t90\t\thungyen-2/6\tĐo tốc độ: Km 30+300 Quốc lộ 39, Hưng Yên (automatic speed camera; coordinates printed)\t2026-12
trafficCamera\t20.95000\t107.08000\t\t\tquangninh-2/1\tNút cũ\t2019-12
trafficCamera\t10.37663\t105.44081\t\t\tangiang-1/1\tMiền Nam\t2025-06
#trafficCamera\t21.00000\t105.70000\t\t\thanoi-2/249\tĐang tắt\t2026-04
trafficCamera\t21.03222\t105.83311\t\t\thanoi-1/67\tBỏ qua theo yêu cầu\t2026-04
"""
SOURCES = """key\tprovince\tauthority\tdate\taddress
hanoi-1\tHà Nội\tCông an TP Hà Nội\t2026-04-01\thttps://a.example/1
hanoi-2\tHà Nội\tCông an TP Hà Nội\t2026-04-01\thttps://a.example/1
bacgiang-1\tBắc Ninh\tCông an TP Bắc Giang\t2025-01-03\thttps://a.example/2
hungyen-2\tHưng Yên\tPhòng CSGT\t2026-12-17\thttps://a.example/3
quangninh-2\tQuảng Ninh\tCông an tỉnh Quảng Ninh\t2019-12-03\thttps://a.example/4
angiang-1\tAn Giang\tPhòng CSGT\t2025-06-12\thttps://a.example/5
"""


def _convert(tmp_path):
    (tmp_path / "c.tsv").write_text(CAMERAS, encoding="utf-8")
    (tmp_path / "s.tsv").write_text(SOURCES, encoding="utf-8")
    out = tmp_path / "out.csv"
    n = vnroad.convert(tmp_path / "c.tsv", tmp_path / "s.tsv", (102.0, 19.85, 108.3, 23.5), {"hanoi-1/67"}, "bản thử", out)
    with out.open(encoding="utf-8", newline="") as f:
        rows = {r["site_id"]: r for r in csv.DictReader(f)}
    assert n == len(rows)
    return out, rows


def test_keeps_only_active_rows_in_the_box(tmp_path):
    _, rows = _convert(tmp_path)
    assert set(rows) == {"hanoi-2/7", "bacgiang-1/1", "hungyen-2/6", "quangninh-2/1"}


def test_planned_and_old_lists_are_doubtful(tmp_path):
    _, rows = _convert(tmp_path)
    assert {k: r["status"] for k, r in rows.items()} == {
        "hanoi-2/7": "planned", "bacgiang-1/1": "", "hungyen-2/6": "", "quangninh-2/1": "unsure"}


def test_rows_name_their_first_source_and_drop_english_remarks(tmp_path):
    _, rows = _convert(tmp_path)
    r = rows["bacgiang-1/1"]
    assert r["location"] == "Ngã ba Hùng Vương - Huyền Quang, Bắc Ninh (Bắc Giang cũ)"
    assert r["source"] == "Công an TP Bắc Giang: https://a.example/2 (toạ độ: bản thử)"
    assert r["source_date"] == "2025-01-03"
    assert rows["hungyen-2/6"]["location"] == "Km 30+300 Quốc lộ 39, Hưng Yên"


def test_output_goes_straight_into_the_road_file(tmp_path):
    out, _ = _convert(tmp_path)
    kinds = {name: kind for _, kind, name in roadsdb.read_cameras(out)}
    assert kinds["Km 30+300 Quốc lộ 39, Hưng Yên"] == roadsdb.CAMERA_SPEED | roadsdb.CAMERA_HEADING | 8 << 3
    assert kinds["Nút dự kiến"] == roadsdb.CAMERA_UNSURE
