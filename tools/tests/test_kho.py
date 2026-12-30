import csv
import json
import sqlite3

from gnavtools import kho

OSM = """<?xml version='1.0' encoding='UTF-8'?>
<osm version="0.6">
  <node id="1" lat="21.0" lon="105.80" version="1" timestamp="2025-03-04T00:00:00Z"><tag k="traffic_sign" v="maxspeed"/><tag k="maxspeed" v="50"/><tag k="direction" v="90"/></node>
  <node id="2" lat="21.0" lon="105.81" version="1" timestamp="2024-01-02T00:00:00Z"><tag k="highway" v="speed_camera"/><tag k="maxspeed" v="80"/></node>
  <node id="3" lat="21.0" lon="105.82" version="1" timestamp="2024-01-02T00:00:00Z"><tag k="highway" v="traffic_signals"/></node>
  <node id="4" lat="21.0" lon="105.83" version="1" timestamp="2024-01-02T00:00:00Z"><tag k="traffic_sign" v="yes"/></node>
  <node id="5" lat="21.0" lon="105.84" version="1" timestamp="2024-01-02T00:00:00Z"><tag k="man_made" v="surveillance"/><tag k="surveillance" v="outdoor"/></node>
  <node id="6" lat="22.0" lon="105.84" version="1" timestamp="2024-01-02T00:00:00Z"/>
  <way id="10" version="1" timestamp="2024-01-02T00:00:00Z"><nd ref="1"/><nd ref="2"/><nd ref="3"/><tag k="highway" v="primary"/><tag k="name" v="Đường A"/><tag k="maxspeed" v="60"/></way>
  <way id="11" version="1" timestamp="2024-01-02T00:00:00Z"><nd ref="3"/><nd ref="4"/><nd ref="5"/><tag k="highway" v="primary"/><tag k="name" v="Đường A"/></way>
</osm>
"""


def osm(tmp_path):
    path = tmp_path / "a.osm"
    path.write_text(OSM, encoding="utf-8")
    return kho.from_osm(path)


def rows(path, fields, *lines):
    with path.open("w", encoding="utf-8", newline="") as f:
        w = csv.DictWriter(f, fieldnames=fields)
        w.writeheader()
        w.writerows(lines)
    return path


def test_sign_values_are_read_from_the_code_or_the_tag():
    assert kho.decode_sign({"traffic_sign": "maxspeed", "maxspeed": "50"}) == ("giới hạn tốc độ", 50)
    assert kho.decode_sign({"traffic_sign": "VN:P.127[60]"}) == ("giới hạn tốc độ", 60)
    assert kho.decode_sign({"traffic_sign": "VN:102"}) == ("cấm đi ngược chiều", None)
    assert kho.decode_sign({"traffic_sign": "P.123a: No left turn"}) == ("cấm rẽ trái", None)
    assert kho.decode_sign({"traffic_sign": "VN:R.420"}) == ("bắt đầu khu đông dân cư", None)
    assert kho.decode_sign({"traffic_sign": "W.245a: Slow down"}) == ("cảnh báo nguy hiểm", None)


def test_speed_sign_for_motorcycles_only_keeps_its_number():
    assert kho.decode_sign({"traffic_sign": "maxspeed", "maxspeed:motorcycle": "50"}) == ("giới hạn tốc độ xe máy", 50)


def test_sign_of_unknown_type_stays_unknown():
    assert kho.decode_sign({"traffic_sign": "yes"}) == ("chưa rõ loại", None)
    assert kho.decode_sign({"traffic_sign": "yes", "maxspeed": "40"}) == ("giới hạn tốc độ", 40)


def test_osm_points_carry_road_date_and_reference(tmp_path):
    items, _ = osm(tmp_path)
    sign = next(i for i in items if i.ref == "node/1")
    assert (sign.kind, sign.type, sign.value, sign.road, sign.heading, sign.source_date) == \
        ("biển", "giới hạn tốc độ", 50, "Đường A", 90.0, "2025-03-04")
    camera = next(i for i in items if i.ref == "node/2")
    assert (camera.kind, camera.type, camera.value) == ("camera", "đo tốc độ", 80)
    assert next(i for i in items if i.ref == "node/3").kind == "đèn"


def test_private_surveillance_cameras_are_left_out(tmp_path):
    items, _ = osm(tmp_path)
    assert "node/5" not in {i.ref for i in items}


def test_traffic_zone_camera_counts_as_traffic(tmp_path):
    path = tmp_path / "z.osm"
    path.write_text(OSM.replace('v="outdoor"/>', 'v="public"/><tag k="surveillance:zone" v="traffic"/>'), encoding="utf-8")
    items, _ = kho.from_osm(path)
    assert next(i for i in items if i.ref == "node/5").type == "giao thông"


def test_second_list_only_fills_gaps():
    def cam(lon, source):
        return kho.Item("camera", "phạt nguội", None, 21.0, lon, None, "", source, "2026-01-01", 3, source)
    have = [cam(105.8, "a")]
    assert kho.fill_gaps(have, [cam(105.8002, "b"), cam(105.9, "b")]) == have + [cam(105.9, "b")]


def test_road_table_separates_known_and_missing_limits(tmp_path):
    _, roads = osm(tmp_path)
    road = roads["Đường A"]
    assert road.limits == {60}
    assert 2.0 < road.known_km < 2.2 and 2.0 < road.missing_km < 2.2


def test_police_cameras_keep_their_doubt(tmp_path):
    f = rows(tmp_path / "c.csv", ["site_id", "location", "camera_type", "source", "source_date", "status", "heading", "lat", "lon", "match"],
             {"site_id": "1", "location": "A - B", "camera_type": "đo tốc độ", "source": "CA", "source_date": "2026-04-01", "status": "", "heading": "", "lat": "21", "lon": "105.8", "match": "fixed"},
             {"site_id": "2", "location": "C - D", "camera_type": "", "source": "CA", "source_date": "2026-04-01", "status": "planned", "heading": "", "lat": "21", "lon": "105.9", "match": "fixed"},
             {"site_id": "3", "location": "E", "camera_type": "", "source": "CA", "source_date": "2026-04-01", "status": "", "heading": "", "lat": "", "lon": "", "match": "not_found"})
    items = kho.from_cameras(f)
    assert [(i.type, i.confidence, i.note) for i in items] == [("đo tốc độ", 3, ""), ("phạt nguội", 1, "dự kiến")]


def test_signs_read_from_photos_must_name_an_allowed_source(tmp_path):
    fields = ["type", "value", "lat", "lon", "heading", "source", "source_date", "confidence", "ref"]
    row = {"type": "giới hạn tốc độ", "value": "50", "lat": "21", "lon": "105.8", "heading": "10", "source": "KartaView", "source_date": "2020-01-01", "confidence": "2", "ref": "p/1"}
    assert kho.from_signs(rows(tmp_path / "s.csv", fields, row))[0].value == 50
    try:
        kho.from_signs(rows(tmp_path / "m.csv", fields, row | {"source": "Mapillary"}))
    except ValueError as e:
        assert "Mapillary" in str(e)
    else:
        raise AssertionError("nguồn cấm dùng cho dẫn đường phải bị từ chối")


def test_store_is_written_as_table_and_map(tmp_path):
    items, roads = osm(tmp_path)
    kho.write(items, roads, tmp_path / "kho", "mốc thử")
    db = sqlite3.connect(tmp_path / "kho" / "kho.sqlite")
    assert db.execute("select count(*) from diem").fetchone()[0] == len(items)
    assert db.execute("select thieu_km > 2 from duong where ten = 'Đường A'").fetchone()[0] == 1
    geo = json.loads((tmp_path / "kho" / "kho.geojson").read_text(encoding="utf-8"))
    assert geo["features"][0]["geometry"]["type"] == "Point" and "ODbL" in geo["attribution"]
