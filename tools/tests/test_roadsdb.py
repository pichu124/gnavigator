import struct

from gnavtools import roadsdb
from gnavtools.osmload import OsmData, Way
from gnavtools.speed_rules import Vehicle

URBAN = (105.7, 20.9, 106.0, 21.2)


def test_limits_prefer_maxspeed_then_default_then_unknown():
    dual = {"highway": "primary", "oneway": "yes", "lanes": "3"}
    assert roadsdb.limits({**dual, "maxspeed": "80"}, Vehicle.CAR, True) == roadsdb.Limits(80, 80, 2)
    assert roadsdb.limits(dual, Vehicle.CAR, True) == roadsdb.Limits(60, 60, 1)
    assert roadsdb.limits(dual, Vehicle.CAR, False) == roadsdb.Limits(0, 0, 0)
    assert roadsdb.limits({"highway": "motorway"}, Vehicle.CAR, True).confidence == 0


def test_limits_by_direction_and_vehicle():
    tags = {"highway": "secondary", "maxspeed:forward": "60", "maxspeed:backward": "40", "maxspeed:motorcycle": "50"}
    assert roadsdb.limits(tags, Vehicle.CAR, True) == roadsdb.Limits(60, 40, 2)
    assert roadsdb.limits(tags, Vehicle.MOTORCYCLE, True) == roadsdb.Limits(50, 50, 2)


def test_access():
    assert not roadsdb.access({"highway": "motorway"}, Vehicle.MOTORCYCLE)
    assert roadsdb.access({"highway": "motorway", "motorcycle": "yes"}, Vehicle.MOTORCYCLE)
    assert not roadsdb.access({"highway": "trunk", "motorcycle": "no"}, Vehicle.MOTORCYCLE)
    assert roadsdb.access({"highway": "trunk", "motor_vehicle": "no", "motorcycle": "yes"}, Vehicle.MOTORCYCLE)
    assert not roadsdb.access({"highway": "trunk", "motor_vehicle": "no", "motorcycle": "yes"}, Vehicle.CAR)


def test_densify_keeps_steps_in_int16():
    pts = roadsdb.densify([(21_000_000, 105_000_000), (21_000_000, 105_000_000), (21_100_000, 105_050_000)])
    assert pts[0] == (21_000_000, 105_000_000) and pts[-1] == (21_100_000, 105_050_000)
    assert all(abs(c - a) <= 32767 and abs(d - b) <= 32767 for (a, b), (c, d) in zip(pts, pts[1:]))


def test_build_header_and_counts(mini):
    blob = roadsdb.build(mini, URBAN, [((105.85, 21.02), 0, "Điểm thử")], "ghi chú")
    assert blob[:4] == b"GNRD"
    n = struct.unpack(">H", blob[6:8])[0]
    assert blob[8:8 + n].decode() == "ghi chú"
    lat, lon, kind, _ = struct.unpack(">iiBI", blob[-13:])
    assert (lat, lon, kind) == (21_020_000, 105_850_000, 0)


def test_reverse_oneway_is_stored_forward():
    way = Way(1, {"highway": "primary", "oneway": "-1", "maxspeed:forward": "40", "maxspeed:backward": "60"},
              [1, 2], [(105.80, 21.00), (105.81, 21.00)])
    blob = roadsdb.build(OsmData(ways=[way]), URBAN, [], "")
    # đầu tệp: magic 4 + phiên bản 2 + chuỗi rỗng 2 + số tên 4 + tên rỗng 2 + số đường 4
    name, flags, layer, cf, cb = struct.unpack(">IBbBB", blob[18:26])
    lat, lon = struct.unpack(">ii", blob[32:40])
    assert flags & roadsdb.ONEWAY and (cf, cb) == (60, 40)
    assert lon == 105_810_000


def test_read_cameras_skips_planned_and_unlocated(tmp_path):
    f = tmp_path / "c.csv"
    f.write_text("location,camera_type,status,match,lat,lon\n"
                 "A,camera AI,,exact,21.0,105.8\nB,camera AI,planned,exact,21.0,105.8\n"
                 "C,camera AI,,ambiguous,,\nD,camera đo tốc độ,,near,21.1,105.9\n", encoding="utf-8")
    assert [(c[1], c[2]) for c in roadsdb.read_cameras(f)] == [(0, "A"), (1, "D")]


def test_high_general_maxspeed_is_unknown_for_motorcycle():
    tags = {"highway": "trunk", "oneway": "yes", "lanes": "4", "maxspeed": "80"}
    assert roadsdb.limits(tags, Vehicle.CAR, True) == roadsdb.Limits(80, 80, 2)
    assert roadsdb.limits(tags, Vehicle.MOTORCYCLE, True) == roadsdb.Limits(0, 0, 0)
    assert roadsdb.limits({**tags, "maxspeed:motorcycle": "60"}, Vehicle.MOTORCYCLE, True) == roadsdb.Limits(60, 60, 2)
