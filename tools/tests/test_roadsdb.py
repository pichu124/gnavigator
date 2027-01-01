import datetime
import struct

from gnavtools import osmload, roadsdb
from gnavtools.osmload import Area, OsmData, Point, Restriction, Way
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
    for general in ({"access": "yes"}, {"motor_vehicle": "yes", "access": "yes"}):
        assert not roadsdb.access({"highway": "motorway", **general}, Vehicle.MOTORCYCLE)
        assert not roadsdb.access({"highway": "trunk", "motorroad": "yes", **general}, Vehicle.MOTORCYCLE)
        assert roadsdb.access({"highway": "motorway", **general}, Vehicle.CAR)
        assert roadsdb.access({"highway": "trunk", **general}, Vehicle.MOTORCYCLE)
    assert not roadsdb.access({"highway": "motorway", "motorcycle": "yes", "name": "Cầu Cao Bồ"}, Vehicle.MOTORCYCLE)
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
    tail = 16 + 12 * len(mini.pois) + 8 * len(mini.signals)  # 4 bộ đếm (cấm rẽ, vùng, địa điểm, đèn), địa điểm và đèn
    lat, lon, kind, _ = struct.unpack(">iiBI", blob[-13 - tail:-tail])
    assert (lat, lon, kind) == (21_020_000, 105_850_000, 0)


def test_reverse_oneway_is_stored_forward():
    way = Way(1, {"highway": "primary", "oneway": "-1", "maxspeed:forward": "40", "maxspeed:backward": "60"},
              [1, 2], [(105.80, 21.00), (105.81, 21.00)])
    blob = roadsdb.build(OsmData(ways=[way]), URBAN, [], "")
    # đầu tệp: magic 4 + phiên bản 2 + chuỗi rỗng 2 + số tên 4 + tên rỗng 2 + số đường 4
    name, flags, layer, cf, cb = struct.unpack(">IBbxBB", blob[18:27])
    lat, lon = struct.unpack(">ii", blob[33:41])
    assert flags & roadsdb.ONEWAY and (cf, cb) == (60, 40)
    assert lon == 105_810_000


def test_read_cameras_marks_doubtful_and_skips_unlocated(tmp_path):
    f = tmp_path / "c.csv"
    f.write_text("location,camera_type,status,match,lat,lon\n"
                 "A,camera AI,,exact,21.0,105.8\nB,camera AI,planned,exact,21.0,105.8\n"
                 "C,camera AI,,ambiguous,,\nD,camera đo tốc độ,,near,21.1,105.9\n"
                 "E,đo tốc độ,unsure,fixed,21.2,105.9\n", encoding="utf-8")
    assert [(c[1], c[2]) for c in roadsdb.read_cameras(f)] == [(0, "A"), (2, "B"), (1, "D"), (3, "E")]


def test_camera_heading_is_packed_with_its_kind(tmp_path):
    f = tmp_path / "c.csv"
    f.write_text("location,camera_type,status,match,lat,lon,heading\n"
                 "Ra,đo tốc độ,planned,fixed,21.0,105.8,256\nVề,camera AI,,fixed,21.0,105.8,359\nKhông rõ,camera AI,,fixed,21.0,105.8,\n",
                 encoding="utf-8")
    kinds = [c[1] for c in roadsdb.read_cameras(f)]
    assert [k & 7 for k in kinds] == [7, 4, 0]
    assert [(k >> 3) * roadsdb.HEADING_STEP for k in kinds] == [258.75, 0, 0]
    assert max(kinds) < 256


def test_cameras_facing_opposite_ways_are_both_kept():
    def kind(deg):
        return roadsdb.CAMERA_UNSURE | roadsdb.CAMERA_HEADING | round(deg / roadsdb.HEADING_STEP) << 3
    out, back, also_out = kind(253), kind(73), kind(250)
    cams = [((105.8, 21.0), out, "ra"), ((105.8002, 21.0), back, "về"), ((105.8003, 21.0), also_out, "ra, ghi hai lần")]
    assert [c[2] for c in roadsdb.drop_doubtful_twins(cams)] == ["ra", "về"]


def test_doubtful_camera_next_to_another_is_dropped():
    sure, plan = 0, roadsdb.CAMERA_UNSURE
    cams = [((105.8000, 21.0), plan, "sát điểm đã có"), ((105.8003, 21.0), sure, "đã có"), ((105.8003, 21.0), sure, "đã có 2"),
            ((105.81, 21.0), plan, "dự kiến"), ((105.8101, 21.0), plan, "dự kiến ghi hai lần")]
    assert [c[2] for c in roadsdb.drop_doubtful_twins(cams)] == ["đã có", "đã có 2", "dự kiến"]


def test_high_general_maxspeed_is_unknown_for_motorcycle():
    tags = {"highway": "trunk", "oneway": "yes", "lanes": "4", "maxspeed": "80"}
    assert roadsdb.limits(tags, Vehicle.CAR, True) == roadsdb.Limits(80, 80, 2)
    assert roadsdb.limits(tags, Vehicle.MOTORCYCLE, True) == roadsdb.Limits(0, 0, 0)
    assert roadsdb.limits({**tags, "maxspeed:motorcycle": "60"}, Vehicle.MOTORCYCLE, True) == roadsdb.Limits(60, 60, 2)


def test_restriction_flags():
    assert roadsdb.restriction_flags({"restriction": "no_left_turn"}) == 6
    assert roadsdb.restriction_flags({"restriction": "only_straight_on"}) == 7
    assert roadsdb.restriction_flags({"restriction": "no_u_turn", "except": "motorcycle;bicycle"}) == 2
    assert roadsdb.restriction_flags({"restriction:motorcycle": "no_left_turn"}) == 4
    assert roadsdb.restriction_flags({"restriction:conditional": "no_left_turn @ (06:00-09:00)"}) == 0


def test_restrictions_and_areas_are_written():
    a = Way(10, {"highway": "primary"}, [1, 2], [(105.80, 21.00), (105.81, 21.00)])
    b = Way(11, {"highway": "primary"}, [2, 3], [(105.81, 21.00), (105.81, 21.01)])
    ring = [(105.80, 21.00), (105.81, 21.00), (105.81, 21.01), (105.80, 21.01), (105.80, 21.00)]
    data = OsmData(ways=[a, b], restrictions=[Restriction({"restriction": "no_left_turn"}, 10, 2, 11),
                                              Restriction({"restriction": "no_left_turn"}, 10, 2, 99)])
    blob = roadsdb.build(data, URBAN, [], "", [Area("water", ring)])
    tail = 4 + 4 + 4 + 3 + 4 * 8  # số đèn; số địa điểm; số vùng, đầu vùng, 4 điểm
    n, frm, lat, lon, to, flags = struct.unpack(">IIiiIB", blob[-tail - 21:-tail])
    assert (n, frm, lat, lon, to, flags) == (1, 0, 21_000_000, 105_810_000, 1, 6)
    assert struct.unpack(">IBH", blob[-tail:-tail + 7]) == (1, 0, 4)


def test_traffic_lights_on_kept_roads_are_written_last():
    a = Way(10, {"highway": "primary"}, [1, 2], [(105.80, 21.00), (105.81, 21.00)])
    lights = [Point(2, {"highway": "traffic_signals"}, (105.81, 21.00)), Point(9, {"highway": "traffic_signals"}, (105.82, 21.00))]
    blob = roadsdb.build(OsmData(ways=[a], signals=lights), URBAN, [], "")
    # Đèn nằm ngoài các đường đã giữ thì bỏ; toạ độ phải trùng khít nút của đường để app nhận ra.
    assert struct.unpack(">IIii", blob[-16:]) == (0, 1, 21_000_000, 105_810_000)


def test_traffic_lights_are_loaded(tmp_path):
    f = tmp_path / "a.osm"
    f.write_text('<osm version="0.6"><node id="1" lat="21.0" lon="105.8"><tag k="highway" v="traffic_signals"/></node>'
                 '<node id="2" lat="21.1" lon="105.8"><tag k="highway" v="crossing"/></node></osm>', encoding="utf-8")
    assert [(p.id, p.lonlat) for p in osmload.load(f).signals] == [(1, (105.8, 21.0))]


def test_simplify_keeps_corners():
    pts = [(105.8, 21.0), (105.805, 21.00001), (105.81, 21.0), (105.81, 21.01)]
    assert roadsdb.simplify(pts, 8) == [pts[0], pts[2], pts[3]]


def test_select_drops_unnamed_small_roads_outside_detail_box():
    def way(i, highway, lon, **tags):
        return Way(i, {"highway": highway, **tags}, [1, 2], [(lon, 21.0), (lon + 0.001, 21.0)])
    ways = [way(1, "residential", 105.8), way(2, "residential", 107.0), way(3, "residential", 107.0, name="Phố X"),
            way(4, "tertiary", 107.0), way(5, "primary_link", 107.0), way(6, "unclassified", 104.0)]
    box = (105.15, 20.52, 106.10, 21.44)
    assert sorted(w.id for w in roadsdb.select(ways, box)) == [1, 3, 4, 5]
    assert len(roadsdb.select(ways, None)) == 6


def test_select_puts_neighbours_together():
    ways = [Way(i, {"highway": "primary"}, [1, 2], [(lon, 21.01), (lon, 21.02)])
            for i, lon in enumerate([105.81, 107.01, 105.82, 107.02])]
    assert [w.id for w in roadsdb.select(ways, None)] == [0, 2, 1, 3]


def test_towns_fill_only_missing_names(tmp_path):
    f = tmp_path / "towns.csv"
    f.write_text("name,lat,lon\nHạ Long,20.95,107.07\nSa Pa,22.3355,103.842\n", encoding="utf-8")
    pois = [Point(1, {"name": "Sa Pa"}, (103.843, 22.336)), Point(2, {"name": "Hạ Long"}, (105.8, 21.0))]
    roadsdb.add_towns(pois, f)
    assert [(p.tags["name"], p.lonlat) for p in pois[2:]] == [("Hạ Long", (107.07, 20.95))]


def _published(tmp_path, today):
    f = tmp_path / "limits.csv"
    f.write_text("name,vehicle,kmh,since,until\nCầu A,car,80,2026-09-27,2027-03-27\nCầu A,motorcycle,40,2026-09-27,\n", encoding="utf-8")
    return roadsdb.read_published(f, datetime.date.fromisoformat(today))


def test_published_limits_count_only_while_in_force(tmp_path):
    assert _published(tmp_path, "2026-12-30") == {("Cầu A", Vehicle.CAR): [(80, None)], ("Cầu A", Vehicle.MOTORCYCLE): [(40, None)]}
    assert _published(tmp_path, "2027-03-28") == {("Cầu A", Vehicle.MOTORCYCLE): [(40, None)]}
    assert _published(tmp_path, "2026-09-26") == {}


def test_published_limit_lowers_the_map_but_never_raises_it():
    assert roadsdb.capped(roadsdb.Limits(90, 60, 2), 80) == roadsdb.Limits(80, 60, 2)
    assert roadsdb.capped(roadsdb.Limits(0, 0, 0), 40) == roadsdb.Limits(40, 40, 2)
    assert roadsdb.capped(roadsdb.Limits(60, 60, 1), 80) == roadsdb.Limits(80, 80, 2)  # số đoán theo luật thì thay hẳn
    assert roadsdb.capped(roadsdb.Limits(90, 60, 2), None) == roadsdb.Limits(90, 60, 2)


def test_published_limit_can_cover_only_part_of_a_road(tmp_path):
    f = tmp_path / "limits.csv"
    f.write_text('name,vehicle,kmh,since,until,bbox\nVành đai,car,60,2026-01-01,,"105.79,21.02,105.81,21.05"\n', encoding="utf-8")
    found = roadsdb.read_published(f, datetime.date(2027, 1, 1))
    assert roadsdb.published_for(found, "Vành đai", Vehicle.CAR, (105.80, 21.03)) == 60
    assert roadsdb.published_for(found, "Vành đai", Vehicle.CAR, (105.85, 20.99)) is None
    assert roadsdb.published_for(found, "Vành đai", Vehicle.MOTORCYCLE, (105.80, 21.03)) is None


def test_published_limit_reaches_only_roads_of_that_name():
    def limits_in(name, highway="trunk", **tags):
        way = Way(1, {"highway": highway, "name": name, **tags}, [1, 2], [(105.80, 21.00), (105.81, 21.00)])
        blob = roadsdb.build(OsmData(ways=[way]), URBAN, [], "", published={("Cầu A", Vehicle.CAR): [(80, None)], ("Cầu A", Vehicle.MOTORCYCLE): [(40, None)]})
        at = blob.index(struct.pack(">ii", 21_000_000, 105_800_000)) - 8
        return struct.unpack(">6B", blob[at:at + 6])
    assert limits_in("Cầu A", maxspeed="90") == (80, 80, 40, 40, 2, 2)
    assert limits_in("Cầu B", maxspeed="90")[0] == 90
    assert limits_in("Cầu A", "trunk_link")[4] < 2, "đường dẫn mang tên cầu không nằm trong thông báo"


def test_second_list_only_fills_gaps_or_confirms_doubtful_points():
    sure, plan = 0, roadsdb.CAMERA_UNSURE
    have = [((105.80, 21.0), sure, "đã có"), ((105.81, 21.0), plan, "dự kiến")]
    more = [((105.8003, 21.0), sure, "trùng"), ((105.8103, 21.0), plan, "vẫn dự kiến"), ((105.8104, 21.0), sure, "đã chạy"),
            ((105.82, 21.0), plan, "chỗ mới"), ((105.8205, 21.0), sure, "chỗ mới, bên kia nút")]
    merged = roadsdb.drop_doubtful_twins(roadsdb.add_missing(have, more))
    assert sorted(c[2] for c in merged) == sorted(["đã có", "đã chạy", "chỗ mới, bên kia nút"])


def test_enforcement_spots_need_a_position_and_a_speed_offence(tmp_path):
    f = tmp_path / "spots.csv"
    f.write_text("location,km,violation,lat,lon\nQuốc lộ 17,Km7,tốc độ,21.0,105.8\nQuốc lộ 1,,tốc độ,,\n"
                 "Ngã tư,,đèn tín hiệu,21.1,105.9\n", encoding="utf-8")
    kind = roadsdb.CAMERA_SPEED | roadsdb.CAMERA_UNSURE | roadsdb.CAMERA_SPOT
    assert roadsdb.read_spots(f) == [((105.8, 21.0), kind, "Quốc lộ 17, Km7")]


def test_spot_gives_way_to_a_speed_camera_but_not_to_other_cameras():
    spot = ((105.80, 21.0), roadsdb.CAMERA_SPEED | roadsdb.CAMERA_UNSURE | roadsdb.CAMERA_SPOT, "chỗ hay phạt")
    light, radar = ((105.8002, 21.0), 0, "đèn đỏ"), ((105.801, 21.0), roadsdb.CAMERA_SPEED, "đo tốc độ")
    assert roadsdb.add_spots([light], [spot]) == [light, spot]
    assert roadsdb.add_spots([radar], [spot]) == [radar]


def test_osm_traffic_cameras_are_added_as_doubtful_and_named_after_their_road():
    data = OsmData()
    data.ways = [Way(1, {"highway": "primary", "name": "Đường A"}, [7, 8], [(105.80, 21.0), (105.81, 21.0)])]
    data.cameras = [
        Point(7, {"highway": "speed_camera", "direction": "10"}, (105.80, 21.0)),
        Point(9, {"man_made": "surveillance", "surveillance:type": "camera", "surveillance:zone": "traffic"}, (105.805, 21.0001)),
        Point(10, {"man_made": "surveillance", "surveillance": "public", "surveillance:type": "camera"}, (105.81, 21.0)),
    ]
    speed, unsure = roadsdb.CAMERA_SPEED, roadsdb.CAMERA_UNSURE
    assert roadsdb.osm_cameras(data) == [((105.80, 21.0), speed | unsure, "Đường A"), ((105.805, 21.0001), unsure, "Đường A")]


def test_osm_cameras_do_not_repeat_known_places_or_each_other():
    known = [((105.80, 21.0), 0, "A - B")]
    found = [((105.8001, 21.0), roadsdb.CAMERA_UNSURE, "Đường A"), ((105.82, 21.0), 3, "Đường B"), ((105.8201, 21.0), 3, "Đường B")]
    assert roadsdb.add_unknown(known, found) == known + [((105.82, 21.0), 3, "Đường B")]
