import csv

import pytest

from gnavtools.cameras import StreetIndex, locate, locate_file, normalize_name
from conftest import FIXTURE


@pytest.fixture(scope="module")
def index(mini):
    return StreetIndex(mini.ways)


def test_normalize_strips_prefix_and_case():
    assert normalize_name("Phố Huế") == normalize_name("huế") == "huế"
    assert normalize_name("Đường  Láng") == "láng"
    # dạng tổ hợp (NFD) và dựng sẵn (NFC) cho cùng kết quả
    assert normalize_name("Nguye\u0302\u0303n") == normalize_name("Nguyễn")


def test_normalize_name_unifies_tone_position():
    assert normalize_name("Yên Hoà") == normalize_name("Yên Hòa")
    assert normalize_name("Hoàng Đạo Thuý") == normalize_name("Hoàng Đạo Thúy")
    assert normalize_name("Nguỵ Như Kon Tum") == normalize_name("Ngụy Như Kon Tum")
    assert normalize_name("Khoẻ") == normalize_name("Khỏe")
    # Không đụng tới vần có phụ âm cuối hay "qu".
    assert normalize_name("Hoàng") == "hoàng"
    assert normalize_name("Quý") == "quý"


def test_single_crossing_is_exact(index):
    loc = locate(index, "Nguyễn Thị Minh Khai", "Phố Huế")
    assert loc.match == "exact"
    assert loc.lonlat == pytest.approx((105.845, 21.0))


def test_dual_carriageway_crossing_is_clustered(index):
    loc = locate(index, "Đại lộ Thăng Long", "Lê Văn Lương")
    assert loc.match == "clustered" and loc.candidates == 2
    assert loc.lonlat == pytest.approx((105.8, 21.0101))


def test_alt_name_is_used(index):
    assert locate(index, "Đại lộ Thăng Long", "Lê Văn Lương kéo dài").match == "clustered"


def test_two_far_crossings_are_ambiguous(index):
    loc = locate(index, "Đường Láng", "Nguyễn Thị Minh Khai")
    assert loc.match == "ambiguous" and loc.lonlat is None


def test_missing_street_and_no_crossing(index):
    assert locate(index, "Phố Không Có", "Phố Huế").match == "street_not_found"
    assert locate(index, "Phố Huế", "Đại lộ Thăng Long").match == "not_found"


def test_street_only_is_line_when_marked(index):
    loc = locate(index, "Phố Huế", "", kind="line")
    assert loc.site_kind == "line" and loc.match == "line"


def test_single_name_point_needs_manual_review(index):
    loc = locate(index, "Ngã tư Sở", "")
    assert loc.site_kind == "point" and loc.match == "manual" and loc.lonlat is None


def test_locate_file_roundtrip(tmp_path):
    src = tmp_path / "in.csv"
    src.write_text(
        "site_id,district,location,street_a,street_b,camera_type,camera_count,source,source_date,kind\n"
        "1,Hai Bà Trưng,Nút giao NTMK – Huế,Nguyễn Thị Minh Khai,Phố Huế,xử lý vi phạm,4,CAHN,2026-04-01,\n"
        "2,Hai Bà Trưng,Phố Huế,Phố Huế,,xử lý vi phạm,2,CAHN,2026-04-01,line\n"
        "3,,Ngã tư Sở,Ngã tư Sở,,,,CAHN,2026-04-01,\n",
        encoding="utf-8",
    )
    out = tmp_path / "out.csv"
    counts = locate_file(src, FIXTURE, out)
    assert counts == {"exact": 1, "line": 1, "manual": 1}
    rows = list(csv.DictReader(out.open(encoding="utf-8")))
    assert rows[0]["lat"] == "21.000000" and rows[1]["site_kind"] == "line"


def test_camera_report_lists_rows_to_review(tmp_path):
    from gnavtools.camera_report import report

    src = tmp_path / "in.csv"
    src.write_text(
        "site_id,district,location,street_a,street_b,camera_type,camera_count,source,source_date,kind\n"
        "1,,NTMK – Huế,Nguyễn Thị Minh Khai,Phố Huế,,,CAHN,2026-04-01,\n"
        "2,,Ngã tư Sở,Ngã tư Sở,,,,CAHN,2026-04-01,\n",
        encoding="utf-8",
    )
    out = tmp_path / "out.csv"
    locate_file(src, FIXTURE, out)
    md = report(str(out))
    assert "Tổng: 2 điểm" in md
    assert "| 2 | Ngã tư Sở | manual |" in md
    assert "NTMK" not in md  # điểm khớp đúng không nằm trong danh sách rà tay
