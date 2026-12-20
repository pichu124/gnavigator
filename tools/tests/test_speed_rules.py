import pytest

from gnavtools.speed_rules import (
    RoadKind, Vehicle, classify_road, default_limit, parse_maxspeed, way_maxspeed,
)


@pytest.mark.parametrize(
    "vehicle,urban,kind,expected",
    [
        (Vehicle.CAR, True, RoadKind.DUAL, 60),
        (Vehicle.CAR, True, RoadKind.SINGLE, 50),
        (Vehicle.MOTORCYCLE, True, RoadKind.DUAL, 60),
        (Vehicle.MOTORCYCLE, True, RoadKind.SINGLE, 50),
        (Vehicle.CAR, False, RoadKind.DUAL, 90),
        (Vehicle.CAR, False, RoadKind.SINGLE, 80),
        (Vehicle.MOTORCYCLE, False, RoadKind.DUAL, 70),
        (Vehicle.MOTORCYCLE, False, RoadKind.SINGLE, 60),
        (Vehicle.MOPED, True, RoadKind.DUAL, 40),
        (Vehicle.MOPED, False, RoadKind.SINGLE, 40),
    ],
)
def test_default_limits_match_plan(vehicle, urban, kind, expected):
    assert default_limit(vehicle, urban, kind) == expected


def test_classify_two_way_is_single():
    rc = classify_road({"highway": "primary"})
    assert rc.kind is RoadKind.SINGLE and rc.basis == "tag"


def test_classify_oneway_by_lanes():
    assert classify_road({"highway": "tertiary", "oneway": "yes", "lanes": "2"}).kind is RoadKind.DUAL
    assert classify_road({"highway": "tertiary", "oneway": "yes", "lanes": "1"}).kind is RoadKind.SINGLE


def test_classify_oneway_without_lanes_is_a_guess():
    rc = classify_road({"highway": "trunk", "oneway": "yes"})
    assert rc.kind is RoadKind.DUAL and rc.basis == "guess"
    rc = classify_road({"highway": "residential", "oneway": "yes"})
    assert rc.kind is RoadKind.SINGLE and rc.basis == "guess"


def test_classify_motorway_has_no_default():
    assert classify_road({"highway": "motorway"}) is None


def test_parse_maxspeed():
    assert parse_maxspeed("50").kmh == 50
    assert parse_maxspeed("50 km/h").kmh == 50
    assert parse_maxspeed("30 mph").kmh == 48
    implicit = parse_maxspeed("VN:urban")
    assert implicit.kmh is None and not implicit.explicit
    assert parse_maxspeed("") is None


def test_way_maxspeed_falls_back_to_directional():
    assert way_maxspeed({"maxspeed:forward": "60"}).kmh == 60
    assert way_maxspeed({}) is None
