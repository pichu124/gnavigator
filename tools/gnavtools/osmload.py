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
class Restriction:
    """Cấm rẽ (type=restriction) tại một nút: từ đường from_way sang đường to_way."""
    tags: dict[str, str]
    from_way: int
    via_node: int
    to_way: int


@dataclass
class Area:
    kind: str  # water | park
    ring: list[LonLat]


# Điểm có tên dùng làm mốc khi định vị camera ("trụ sở Liên Hợp Quốc", "bến xe Giáp Bát"…).
POI_KEYS = ("amenity", "shop", "tourism", "office", "building", "leisure", "public_transport",
            "railway", "aeroway", "historic", "landuse", "place", "man_made", "healthcare", "bridge")


@dataclass
class OsmData:
    ways: list[Way] = field(default_factory=list)
    cameras: list[Point] = field(default_factory=list)
    pois: list[Point] = field(default_factory=list)
    enforcement_relations: list[dict[str, str]] = field(default_factory=list)
    restrictions: list["Restriction"] = field(default_factory=list)
    signals: list[Point] = field(default_factory=list)  # đèn giao thông


def traffic_camera(tags: dict[str, str]) -> str | None:
    """Loại camera nếu là camera giao thông; None với camera an ninh, camera nhà riêng."""
    if tags.get("highway") == "speed_camera" or tags.get("enforcement") == "maxspeed":
        return "đo tốc độ"
    if tags.get("enforcement") or tags.get("surveillance:type") == "ALPR" \
            or "traffic" in (tags.get("surveillance"), tags.get("surveillance:zone")):
        return "giao thông"
    return None


def is_camera_node(tags: dict[str, str]) -> bool:
    if traffic_camera(tags):
        return True
    return (
        tags.get("man_made") == "surveillance"
        and tags.get("surveillance:type") in {"camera", "ALPR"}
        and tags.get("surveillance") in {"traffic", "public"}
    )


def is_poi(tags: dict[str, str]) -> bool:
    return bool(tags.get("name")) and "highway" not in tags and any(k in tags for k in POI_KEYS)


class _Handler(osmium.SimpleHandler):
    def __init__(self) -> None:
        super().__init__()
        self.data = OsmData()

    def node(self, n: osmium.osm.Node) -> None:
        if not n.tags:
            return
        tags = {t.k: t.v for t in n.tags}
        if not n.location.valid():
            return
        if is_camera_node(tags):
            self.data.cameras.append(Point(n.id, tags, (n.location.lon, n.location.lat)))
        if is_poi(tags):
            self.data.pois.append(Point(n.id, tags, (n.location.lon, n.location.lat)))
        if tags.get("highway") == "traffic_signals":
            self.data.signals.append(Point(n.id, tags, (n.location.lon, n.location.lat)))

    def way(self, w: osmium.osm.Way) -> None:
        hw = w.tags.get("highway")
        if hw not in VEHICLE_HIGHWAYS:
            tags = {t.k: t.v for t in w.tags}
            if is_poi(tags):
                pts = [(nd.location.lon, nd.location.lat) for nd in w.nodes if nd.location.valid()]
                if pts:
                    lon = sum(p[0] for p in pts) / len(pts)
                    lat = sum(p[1] for p in pts) / len(pts)
                    self.data.pois.append(Point(w.id, tags, (lon, lat)))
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
        elif r.tags.get("type") == "restriction":
            by_role: dict[str, list[tuple[str, int]]] = {}
            for m in r.members:
                by_role.setdefault(m.role, []).append((m.type, m.ref))
            f, v, t = (by_role.get(k, []) for k in ("from", "via", "to"))
            # Chỉ nhận dạng đơn giản: một đường vào, một nút, một đường ra.
            if [x[0] for x in f] == ["w"] and [x[0] for x in v] == ["n"] and [x[0] for x in t] == ["w"]:
                self.data.restrictions.append(Restriction({x.k: x.v for x in r.tags}, f[0][1], v[0][1], t[0][1]))


def load(path: str | Path) -> OsmData:
    handler = _Handler()
    handler.apply_file(str(path), locations=True)
    return handler.data


class _AreaHandler(osmium.SimpleHandler):
    def __init__(self) -> None:
        super().__init__()
        self.areas: list[Area] = []

    def area(self, a: osmium.osm.Area) -> None:
        if a.tags.get("natural") == "water" or a.tags.get("waterway") == "riverbank":
            kind = "water"
        elif a.tags.get("leisure") in {"park", "garden"}:
            kind = "park"
        else:
            return
        for ring in a.outer_rings():
            pts = [(n.lon, n.lat) for n in ring if n.location.valid()]
            if len(pts) >= 4:
                self.areas.append(Area(kind, pts))


def load_areas(path: str | Path) -> list[Area]:
    """Mặt nước và công viên, để vẽ nền bản đồ trên điện thoại."""
    handler = _AreaHandler()
    handler.apply_file(str(path), locations=True)
    return handler.areas
