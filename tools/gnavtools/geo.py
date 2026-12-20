"""Hình học đơn giản trên toạ độ WGS84 (lon, lat)."""

from __future__ import annotations

import math
from typing import Iterable, Sequence

EARTH_RADIUS_M = 6_371_008.8

LonLat = tuple[float, float]
BBox = tuple[float, float, float, float]  # min_lon, min_lat, max_lon, max_lat


def haversine_m(a: LonLat, b: LonLat) -> float:
    lon1, lat1 = map(math.radians, a)
    lon2, lat2 = map(math.radians, b)
    dlat = lat2 - lat1
    dlon = lon2 - lon1
    h = math.sin(dlat / 2) ** 2 + math.cos(lat1) * math.cos(lat2) * math.sin(dlon / 2) ** 2
    return 2 * EARTH_RADIUS_M * math.asin(math.sqrt(h))


def line_length_m(coords: Sequence[LonLat]) -> float:
    return sum(haversine_m(coords[i], coords[i + 1]) for i in range(len(coords) - 1))


def centroid(points: Iterable[LonLat]) -> LonLat:
    pts = list(points)
    return (sum(p[0] for p in pts) / len(pts), sum(p[1] for p in pts) / len(pts))


def in_bbox(p: LonLat, box: BBox) -> bool:
    return box[0] <= p[0] <= box[2] and box[1] <= p[1] <= box[3]


def parse_bbox(text: str) -> BBox:
    parts = [float(x) for x in text.split(",")]
    if len(parts) != 4:
        raise ValueError(f"bbox cần 4 số min_lon,min_lat,max_lon,max_lat: {text!r}")
    return parts[0], parts[1], parts[2], parts[3]
