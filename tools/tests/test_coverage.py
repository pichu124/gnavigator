import pytest

from gnavtools.coverage import analyse, to_json, to_markdown


def test_loader_keeps_vehicle_roads_only(mini):
    ids = {w.id for w in mini.ways}
    assert 107 not in ids  # footway
    assert {100, 101, 102, 103, 104, 105, 106, 108} <= ids
    assert [c.id for c in mini.cameras] == [30]


def test_coverage_whole_file(mini):
    [rep] = analyse(mini, [("all", None)])
    sec = rep.classes["secondary"]
    assert sec.ways == 1
    assert sec.km == pytest.approx(1.04, abs=0.02)  # 0.01° kinh độ ở vĩ độ 21 ≈ 1.04 km
    assert sec.km_maxspeed == pytest.approx(sec.km)
    trunk = rep.classes["trunk"]
    assert trunk.ways == 2
    assert trunk.km_maxspeed == pytest.approx(trunk.km / 2, rel=0.01)
    assert trunk.km_maxspeed_implicit == pytest.approx(trunk.km / 2, rel=0.01)
    # 80 km/h khác mặc định 60 của đường đôi nội đô
    assert trunk.km_maxspeed_differs == pytest.approx(trunk.km_maxspeed)
    assert rep.classes["primary"].km_motorcycle_rule > 0
    assert rep.cameras == {"highway=speed_camera": 1}


def test_coverage_bbox_excludes_outside(mini):
    [inner] = analyse(mini, [("inner", (105.78, 20.98, 105.86, 21.04))])
    assert "motorway" not in inner.classes


def test_reports_render(mini):
    reps = analyse(mini, [("all", None)])
    md = to_markdown(reps, "fixture")
    assert "đường chính" in md and "| secondary |" in md
    data = to_json(reps)
    assert data["all"]["cameras"]["highway=speed_camera"] == 1
