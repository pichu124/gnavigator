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


# --- Định vị bổ sung: đi sát nhau, theo mốc, theo điểm lân cận (dữ liệu dựng tay) ---

from gnavtools import osmload
from gnavtools.cameras import Located, landmark_fragments, locate_row, resolve_by_neighbors


def _way(wid, name, coords, start_node):
    return osmload.Way(wid, {"highway": "primary", "name": name}, list(range(start_node, start_node + len(coords))), coords)


@pytest.fixture()
def synth():
    ways = [
        _way(1, "Phố A", [(105.800, 21.000), (105.810, 21.000)], 100),
        # Phố B dừng cách Phố A khoảng 20 m, không chung nút.
        _way(2, "Phố B", [(105.805, 21.010), (105.805, 21.0002)], 200),
        _way(3, "Phố C", [(105.820, 21.000), (105.830, 21.000)], 300),
    ]
    pois = [
        osmload.Point(9, {"name": "Học viện Ngân hàng", "amenity": "university"}, (105.8251, 21.0008)),
        osmload.Point(10, {"name": "Bến xe Giáp Bát", "amenity": "bus_station"}, (105.900, 21.100)),
    ]
    return StreetIndex(ways, pois)


def test_near_roads_without_shared_node(synth):
    loc = locate(synth, "Phố A", "Phố B")
    assert loc.match == "near"
    assert loc.lonlat == pytest.approx((105.805, 21.0001), abs=1e-4)


def test_landmark_snaps_to_street(synth):
    row = {"street_a": "Phố C", "street_b": "", "location": "Phố C - HV Ngân Hàng",
           "transcription_note": "mốc: Học viện Ngân hàng"}
    loc = locate_row(synth, row)
    assert loc.match == "landmark" and "Học viện Ngân hàng" in loc.note
    assert loc.lonlat == pytest.approx((105.825, 21.0), abs=1e-3)


def test_landmark_too_far_from_street_is_ignored(synth):
    row = {"street_a": "Phố C", "street_b": "", "location": "Phố C - bến xe", "transcription_note": "mốc: Bến xe Giáp Bát"}
    assert locate_row(synth, row).match == "manual"


def test_landmark_without_a_known_street_is_not_guessed(synth):
    for street in ("", "Phố Không Có"):
        row = {"street_a": street, "street_b": "", "location": "Trước cổng Học viện Ngân hàng"}
        assert locate_row(synth, row).lonlat is None


def test_landmark_fragments_skip_street_and_short_bits():
    frags = landmark_fragments("Kim Mã - trụ sở Liên Hợp Quốc", "mốc: trụ sở Liên Hợp Quốc; nguồn ghi \"x\"", "Kim Mã")
    assert frags == ["trụ sở liên hợp quốc"]


def test_resolve_by_neighbors_picks_nearby_option():
    near_ref = (105.85, 21.03)
    rows = [
        (1, Located("point", near_ref, "exact", 1)),
        (2, Located("point", (105.851, 21.031), "exact", 1)),
        (3, Located("point", None, "ambiguous", 2, "2 chỗ", [(105.70, 20.95), (105.852, 21.029)])),
        (4, Located("point", (105.849, 21.032), "clustered", 2)),
    ]
    resolve_by_neighbors(rows)
    loc = rows[2][1]
    assert loc.match == "by_neighbors" and loc.lonlat == (105.852, 21.029)


def test_resolve_by_neighbors_leaves_unclear_cases():
    rows = [
        (1, Located("point", (105.85, 21.03), "exact", 1)),
        (2, Located("point", None, "ambiguous", 2, "2 chỗ", [(105.851, 21.03), (105.849, 21.03)])),
    ]
    resolve_by_neighbors(rows)
    assert rows[1][1].match == "ambiguous"


def test_landmark_needs_whole_words():
    from gnavtools.cameras import _has_words
    assert _has_words("chung cư ngõ 106 lê trọng tấn", "ngõ 10") is False
    assert _has_words("học viện ngân hàng", "ngân hàng") is True


def test_road_number_stands_in_for_name():
    def numbered(wid, tags, coords, start):
        return osmload.Way(wid, {"highway": "trunk", **tags}, list(range(start, start + len(coords))), coords)
    index = StreetIndex([
        numbered(1, {"name": "Cầu Giấy", "ref": "QL32"}, [(105.80, 21.0), (105.81, 21.0)], 1),
        numbered(2, {"name": "Quốc lộ 32"}, [(105.81, 21.0), (105.82, 21.0)], 2),
        numbered(3, {"ref": "ĐT.419;ĐT.420"}, [(105.80, 21.0), (105.80, 21.01)], 10),
        numbered(4, {"name": "Tỉnh lộ 360"}, [(105.82, 21.0), (105.82, 21.01)], 3),
    ])
    index.by_ref["tỉnh 419"][0].node_ids[0] = 1  # chung nút với đầu Cầu Giấy
    assert locate(index, "Quốc lộ 32", "Đường tỉnh 360").lonlat == pytest.approx((105.82, 21.0))
    # Đoạn mang tên "Quốc lộ 32" không cắt đường 419, nhưng đoạn mang số hiệu QL32 thì có.
    assert locate(index, "Quốc lộ 32", "Đường 419").lonlat == pytest.approx((105.80, 21.0))


def test_name_with_older_name_in_brackets():
    index = StreetIndex([_way(1, "Phố Lương Khánh Thiện (Phố Ga)", [(106.0, 20.0), (106.1, 20.0)], 1)])
    assert index.ways("Lương Khánh Thiện") and index.ways("Phố Lương Khánh Thiện (Phố Ga)")


def test_hand_read_position_wins(synth):
    loc = locate_row(synth, {"street_a": "Phố A", "street_b": "Phố B", "location": "x", "lat": "20.9", "lon": "105.7"})
    assert (loc.match, loc.lonlat) == ("fixed", (105.7, 20.9))
