"""Đọc đường và điểm liên quan từ tệp OpenStreetMap (.osm, .osm.pbf) bằng pyosmium."""

from __future__ import annotations

from dataclasses import dataclass, field
from pathlib import Path

import osmium

from .geo import LonLat

# Các cấp đường xe cơ giới đi được; dùng cho độ phủ và khớp đường.
VEHICLE_HIGHWAYS = {
    "motorway", "motorway_link", "trunk", "trunk_link", "primary", "primary_link",
    "secondary", "secondary_link", "tertiary", "tertiary_link", "unclassified",
    "residential", "living_street", "service",
}
MAIN_HIGHWAYS = {
    "motorway", "motorway_link", "trunk", "trunk_link", "primary", "primary_link",
    "secondary", "secondary_link", "tertiary", "tertiary_link",
}


@dataclass
class Way:
    id: int
    tags: dict[str, str]
    node_ids: list[int]
    coords: list[LonLat]

    @property
    def highway(self) -> str:
        return self.tags.get("highway", "")


@dataclass
class Point:
    id: int
    tags: dict[str, str]
    lonlat: LonLat


@dataclass
class OsmData:
    ways: list[Way] = field(default_factory=list)
    cameras: list[Point] = field(default_factory=list)
    enforcement_relations: list[dict[str, str]] = field(default_factory=list)


def is_camera_node(tags: dict[str, str]) -> bool:
    if tags.get("highway") == "speed_camera":
        return True
    if tags.get("enforcement"):
        return True
    return (
        tags.get("man_made") == "surveillance"
        and tags.get("surveillance:type") in {"camera", "ALPR"}
        and tags.get("surveillance") in {"traffic", "public"}
    )


class _Handler(osmium.SimpleHandler):
    def __init__(self) -> None:
        super().__init__()
        self.data = OsmData()

    def node(self, n: osmium.osm.Node) -> None:
        if not n.tags:
            return
        tags = {t.k: t.v for t in n.tags}
        if is_camera_node(tags) and n.location.valid():
            self.data.cameras.append(Point(n.id, tags, (n.location.lon, n.location.lat)))

    def way(self, w: osmium.osm.Way) -> None:
        hw = w.tags.get("highway")
        if hw not in VEHICLE_HIGHWAYS:
            return
        coords: list[LonLat] = []
        node_ids: list[int] = []
        for nd in w.nodes:
            if not nd.location.valid():
                continue
            coords.append((nd.location.lon, nd.location.lat))
            node_ids.append(nd.ref)
        if len(coords) < 2:
            return
        self.data.ways.append(Way(w.id, {t.k: t.v for t in w.tags}, node_ids, coords))

    def relation(self, r: osmium.osm.Relation) -> None:
        if r.tags.get("type") == "enforcement":
            self.data.enforcement_relations.append({t.k: t.v for t in r.tags})


def load(path: str | Path) -> OsmData:
    handler = _Handler()
    handler.apply_file(str(path), locations=True)
    return handler.data
