"""Dựng roads.bin: đường, giới hạn tốc độ và camera cho app điện thoại.

    python -m gnavtools.roadsdb osm/north.osm.pbf --urban 105.74,20.95,105.92,21.10 \
        --detail 105.15,20.52,106.10,21.44 \
        --cameras osm/cameras/2026-04-01-located.csv --note "mốc dữ liệu ..." --out roads.bin

Định dạng (số nguyên big-endian; đọc bằng android/app/.../safety/RoadData.kt):
    "GNRD", u16 phiên bản, chuỗi ghi chú nguồn
    u32 số tên, mỗi tên là một chuỗi (tên 0 là chuỗi rỗng)
    u32 số đường, mỗi đường:
        u32 tên, u8 cờ, i8 tầng, u8 cấp đường (chỉ số trong CLASSES),
        u8 x 4 giới hạn (ô tô xuôi, ô tô ngược, xe máy xuôi, xe máy ngược), u8 x 2 độ tin cậy (ô tô, xe máy),
        u16 số điểm, i32 lat, i32 lon (độ x 1e6), rồi (i16 dlat, i16 dlon) cho các điểm sau
    u32 số camera, mỗi camera: i32 lat, i32 lon, u8 loại (1 đo tốc độ, 2 chưa chắc chắn, 4 có chiều đi;
        5 bit còn lại là chiều đi, đơn vị 11,25 độ, 0 = bắc), u32 tên
    u32 số cấm rẽ, mỗi cái: u32 đường vào, i32 lat, i32 lon của nút, u32 đường ra, u8 cờ
        (1 "chỉ được đi" thay vì "cấm", 2 áp dụng cho ô tô, 4 áp dụng cho xe máy)
    u32 số vùng nền, mỗi vùng: u8 loại (0 nước, 1 công viên), u16 số điểm, rồi i32 lat, i32 lon mỗi điểm
    u32 số địa điểm có tên, mỗi điểm: u32 tên, i32 lat, i32 lon
Chuỗi: u16 độ dài byte + UTF-8.

Độ tin cậy: 0 không rõ (giới hạn 0), 1 mặc định theo Thông tư 38, 2 thẻ maxspeed của OSM.
"""

from __future__ import annotations

import argparse
import csv
import math
import struct
from dataclasses import dataclass
from pathlib import Path

from . import osmload
from .cameras import LOCATED
from .geo import BBox, LonLat, haversine_m, in_bbox, parse_bbox
from .speed_rules import Vehicle, classify_road, default_limit, parse_maxspeed

MAGIC = b"GNRD"
VERSION = 2

ONEWAY, NO_MOTORCYCLE, NO_CAR, MINOR = 1, 2, 4, 8  # MINOR: đường nội bộ, lối vào
RESTRICTED, ROUNDABOUT, ALLEY = 16, 32, 64  # RESTRICTED: chỉ dành cho người có việc (access=private…)
CLASSES = ["motorway", "motorway_link", "trunk", "trunk_link", "primary", "primary_link", "secondary",
           "secondary_link", "tertiary", "tertiary_link", "unclassified", "residential", "living_street", "service"]
RESTRICTED_VALUES = {"private", "destination", "delivery", "customers"}
AREA_KINDS = {"water": 0, "park": 1}
CAMERA_SPEED, CAMERA_UNSURE, CAMERA_HEADING = 1, 2, 4
HEADING_STEP = 11.25
CAMERA_TWIN_M = 60.0  # hai điểm trong khoảng này coi là cùng một nút
MIN_AREA_M2 = 5_000.0
AREA_TOLERANCE_M = 8.0
ALLOWED = {"yes", "designated", "permissive", "destination", "delivery", "customers", "private"}
MAX_DELTA = 32_767
MOTORCYCLE_MAX = 70
CELL_DEG = 0.05


@dataclass
class Limits:
    forward: int
    backward: int
    confidence: int


def access(tags: dict[str, str], vehicle: Vehicle) -> bool:
    """Xe có được đi không: thẻ riêng nhất thắng (motorcycle > motor_vehicle > vehicle > access)."""
    own = "motorcycle" if vehicle is Vehicle.MOTORCYCLE else "motorcar"
    if vehicle is Vehicle.MOTORCYCLE and (tags.get("highway", "").startswith("motorway") or tags.get("motorroad") == "yes"):
        # Đường cao tốc và đường dành cho ô tô: chỉ thẻ riêng cho xe máy mới tính. Thẻ chung (access=yes,
        # motor_vehicle=yes) có cả ở cao tốc cấm xe máy như Mai Sơn - Quốc lộ 45.
        # Riêng Cao Bồ - Mai Sơn, OSM ghi motorcycle=yes cho cả 20 km dù là cao tốc: bỏ qua thẻ đó.
        return tags.get("motorcycle") in ALLOWED and "Cao Bồ" not in tags.get("name", "")
    for key in (own, "motor_vehicle", "vehicle", "access"):
        value = tags.get(key)
        if value == "no":
            return False
        if value in ALLOWED:
            return True
    return True


def limits(tags: dict[str, str], vehicle: Vehicle, urban: bool) -> Limits:
    suffix = ":motorcycle" if vehicle is Vehicle.MOTORCYCLE else ":motorcar"

    def explicit(*keys: str) -> int | None:
        for key in keys:
            ms = parse_maxspeed(tags.get(key))
            if ms is not None and ms.explicit and ms.kmh and ms.kmh <= 120:
                return ms.kmh
        return None

    fwd = explicit(f"maxspeed{suffix}:forward", f"maxspeed{suffix}", "maxspeed:forward", "maxspeed")
    bwd = explicit(f"maxspeed{suffix}:backward", f"maxspeed{suffix}", "maxspeed:backward", "maxspeed")
    if fwd or bwd:
        # maxspeed chung trên 70 thường là mức của ô tô; xe mô tô tối đa 70 nếu không có biển riêng
        # (TT38, Bảng 2). Không biết chắc thì để không rõ, tránh im lặng khi xe máy đang vượt.
        if vehicle is Vehicle.MOTORCYCLE and not any(k.startswith("maxspeed:motorcycle") for k in tags):
            fwd, bwd = (v if v and v <= MOTORCYCLE_MAX else None for v in (fwd, bwd))
            if not fwd and not bwd:
                return Limits(0, 0, 0)
        return Limits(fwd or 0, bwd or 0, 2)
    road = classify_road(tags)
    # Ngoài nội đô chưa biết đoạn nào là khu đông dân cư, nên không đoán.
    if road is None or not urban:
        return Limits(0, 0, 0)
    kmh = default_limit(vehicle, True, road.kind)
    return Limits(kmh, kmh, 1)


def _int(text: str | None) -> int:
    try:
        return max(-5, min(5, int(text or "0")))
    except ValueError:
        return 0


def _string(text: str) -> bytes:
    raw = text.encode("utf-8")
    return struct.pack(">H", len(raw)) + raw


def _e6(p: LonLat) -> tuple[int, int]:
    return round(p[1] * 1e6), round(p[0] * 1e6)


def densify(points: list[tuple[int, int]]) -> list[tuple[int, int]]:
    """Chèn điểm giữa để mọi bước nhảy vừa i16; bỏ điểm trùng."""
    out = [points[0]]
    for lat, lon in points[1:]:
        lat0, lon0 = out[-1]
        if (lat, lon) == (lat0, lon0):
            continue
        n = max(abs(lat - lat0), abs(lon - lon0)) // MAX_DELTA + 1
        for i in range(1, n + 1):
            out.append((lat0 + (lat - lat0) * i // n, lon0 + (lon - lon0) * i // n))
    return out


def simplify(points: list[LonLat], tolerance_m: float) -> list[LonLat]:
    """Douglas-Peucker, không đệ quy."""
    if len(points) < 3:
        return points
    k = math.cos(math.radians(points[0][1])) * 111_320
    xy = [(p[0] * k, p[1] * 111_320) for p in points]
    keep = {0, len(points) - 1}
    stack = [(0, len(points) - 1)]
    while stack:
        a, b = stack.pop()
        (ax, ay), (bx, by) = xy[a], xy[b]
        dx, dy = bx - ax, by - ay
        d2 = dx * dx + dy * dy
        best, at = tolerance_m, -1
        for i in range(a + 1, b):
            px, py = xy[i][0] - ax, xy[i][1] - ay
            t = max(0.0, min(1.0, (px * dx + py * dy) / d2)) if d2 else 0.0
            d = math.hypot(px - t * dx, py - t * dy)
            if d > best:
                best, at = d, i
        if at >= 0:
            keep.add(at)
            stack += [(a, at), (at, b)]
    return [points[i] for i in sorted(keep)]


def area_m2(ring: list[LonLat]) -> float:
    k = math.cos(math.radians(ring[0][1])) * 111_320
    pts = [((p[0] - ring[0][0]) * k, (p[1] - ring[0][1]) * 111_320) for p in ring]
    return abs(sum(a[0] * b[1] - b[0] * a[1] for a, b in zip(pts, pts[1:] + pts[:1]))) / 2


def restriction_flags(tags: dict[str, str]) -> int:
    """0 nếu không áp dụng cho ô tô lẫn xe máy (hoặc chỉ theo giờ)."""
    flags = 0
    exempt = set(tags.get("except", "").split(";"))
    for bit, own, name in ((2, "restriction:motorcar", "motorcar"), (4, "restriction:motorcycle", "motorcycle")):
        value = tags.get(own) or tags.get("restriction") or ""
        if name in exempt or not value.startswith(("no_", "only_")):
            continue
        flags |= bit
        if value.startswith("only_"):
            flags |= 1
    return flags if flags & 6 else 0


class Names:
    def __init__(self) -> None:
        self.index = {"": 0}

    def add(self, name: str) -> int:
        return self.index.setdefault(name, len(self.index))


def read_cameras(path: Path) -> list[tuple[LonLat, int, str]]:
    """Các điểm đã định vị được; điểm dự kiến (planned) hoặc vị trí chỉ ước được (unsure) mang cờ CAMERA_UNSURE."""
    out = []
    with path.open(encoding="utf-8", newline="") as f:
        for row in csv.DictReader(f):
            if row["match"] not in LOCATED or not row["lat"]:
                continue
            kind = CAMERA_SPEED if "tốc độ" in (row.get("camera_type") or "") else 0
            if row.get("status") in ("planned", "unsure"):
                kind |= CAMERA_UNSURE
            if row.get("heading"):
                kind |= CAMERA_HEADING | round(float(row["heading"]) / HEADING_STEP) % 32 << 3
            out.append(((float(row["lon"]), float(row["lat"])), kind, row["location"]))
    return out


def _opposite(a: int, b: int) -> bool:
    return bool(a & b & CAMERA_HEADING) and 8 < ((a >> 3) - (b >> 3)) % 32 < 24


def drop_doubtful_twins(cameras: list[tuple[LonLat, int, str]]) -> list[tuple[LonLat, int, str]]:
    """Bỏ điểm chưa chắc nằm sát một điểm đã có, để một nút không hiện hai dấu trái nghĩa nhau.
    Hai camera cùng chỗ nhưng mỗi cái nhìn một chiều đường thì giữ cả hai."""
    kept = [c for c in cameras if not c[1] & CAMERA_UNSURE]
    for c in cameras:
        if c[1] & CAMERA_UNSURE and all(haversine_m(c[0], k[0]) > CAMERA_TWIN_M or _opposite(c[1], k[1]) for k in kept):
            kept.append(c)
    return kept


def select(ways: list[osmload.Way], detail: BBox | None) -> list[osmload.Way]:
    """Trong khung [detail] giữ mọi đường; ngoài khung bỏ đường nhỏ không tên cho nhẹ. Rồi xếp các đường gần nhau
    đứng cạnh nhau trong tệp, để khi tìm tuyến ngắn app chỉ phải đụng tới một phần nhỏ của dữ liệu."""
    def keep(w: osmload.Way) -> bool:
        return (detail is None or w.highway in osmload.MAIN_HIGHWAYS or bool(w.tags.get("name"))
                or any(in_bbox(p, detail) for p in w.coords))

    def cell(w: osmload.Way) -> tuple[int, int]:
        lon, lat = w.coords[0]
        return int(lat / CELL_DEG), int(lon / CELL_DEG)

    return sorted(filter(keep, ways), key=cell)


def add_towns(pois: list[osmload.Point], path: Path) -> None:
    """Thêm tên thành phố, thị trấn mà OSM không còn điểm riêng sau đợt sáp nhập (ví dụ Hạ Long)."""
    known: dict[str, list[osmload.LonLat]] = {}
    for p in pois:
        known.setdefault(p.tags["name"].casefold(), []).append(p.lonlat)
    with path.open(encoding="utf-8", newline="") as f:
        for r in csv.DictReader(f):
            at = (float(r["lon"]), float(r["lat"]))
            if all(max(abs(q[0] - at[0]), abs(q[1] - at[1])) > 0.01 for q in known.get(r["name"].casefold(), [])):
                pois.append(osmload.Point(0, {"name": r["name"], "place": "town"}, at))


def build(data: osmload.OsmData, urban: BBox, cameras: list[tuple[LonLat, int, str]], note: str,
          areas: list[osmload.Area] | None = None) -> bytes:
    names = Names()
    ways = bytearray()
    n_ways = 0
    way_index: dict[int, int] = {}
    node_at: dict[int, tuple[int, int]] = {}
    via_nodes = {r.via_node for r in data.restrictions}
    for w in data.ways:
        tags = w.tags
        coords = list(w.coords)
        reverse = tags.get("oneway") == "-1"
        if reverse:
            coords.reverse()
        points = densify([_e6(p) for p in coords])
        if len(points) < 2 or len(points) > 65_535:
            continue
        car_ok, moto_ok = access(tags, Vehicle.CAR), access(tags, Vehicle.MOTORCYCLE)
        if not car_ok and not moto_ok:
            continue
        flags = 0
        if reverse or tags.get("oneway") in {"yes", "1", "true"} or tags.get("junction") == "roundabout" \
                or (tags.get("highway") == "motorway" and tags.get("oneway") != "no"):
            flags |= ONEWAY
        flags |= 0 if moto_ok else NO_MOTORCYCLE
        flags |= 0 if car_ok else NO_CAR
        flags |= MINOR if tags.get("highway") in {"service", "living_street"} else 0
        flags |= RESTRICTED if any(tags.get(k) in RESTRICTED_VALUES for k in ("access", "motor_vehicle", "vehicle")) else 0
        flags |= ROUNDABOUT if tags.get("junction") in {"roundabout", "circular"} else 0
        flags |= ALLEY if tags.get("service") in {"alley", "driveway", "parking_aisle"} else 0
        for nid, p in zip(w.node_ids, w.coords):
            if nid in via_nodes:
                node_at[nid] = _e6(p)
        way_index[w.id] = n_ways
        in_urban = in_bbox(w.coords[len(w.coords) // 2], urban)
        car, moto = limits(tags, Vehicle.CAR, in_urban), limits(tags, Vehicle.MOTORCYCLE, in_urban)
        if reverse:
            car.forward, car.backward = car.backward, car.forward
            moto.forward, moto.backward = moto.backward, moto.forward
        layer = _int(tags.get("layer")) or (1 if tags.get("bridge", "no") != "no" else 0)
        ways += struct.pack(">IBb7BH", names.add(tags.get("name", "")), flags, layer,
                            CLASSES.index(tags["highway"]), car.forward, car.backward,
                            moto.forward, moto.backward, car.confidence, moto.confidence, len(points))
        ways += struct.pack(">ii", *points[0])
        for (a, b), (c, d) in zip(points, points[1:]):
            ways += struct.pack(">hh", c - a, d - b)
        n_ways += 1
    cams = bytearray()
    for lonlat, kind, name in cameras:
        cams += struct.pack(">iiBI", *_e6(lonlat), kind, names.add(name))
    turns = bytearray()
    n_turns = 0
    for r in data.restrictions:
        flags = restriction_flags(r.tags)
        if flags and r.from_way in way_index and r.to_way in way_index and r.via_node in node_at:
            turns += struct.pack(">IiiIB", way_index[r.from_way], *node_at[r.via_node], way_index[r.to_way], flags)
            n_turns += 1
    ground = bytearray()
    n_areas = 0
    for a in areas or []:
        if area_m2(a.ring) < MIN_AREA_M2:
            continue
        ring = simplify(a.ring[:-1] if a.ring[0] == a.ring[-1] else a.ring, AREA_TOLERANCE_M)
        if not 3 <= len(ring) <= 65_535:
            continue
        ground += struct.pack(">BH", AREA_KINDS[a.kind], len(ring))
        for p in ring:
            ground += struct.pack(">ii", *_e6(p))
        n_areas += 1
    places = bytearray()
    for p in data.pois:
        places += struct.pack(">Iii", names.add(p.tags["name"]), *_e6(p.lonlat))
    out = bytearray(MAGIC + struct.pack(">H", VERSION) + _string(note))
    out += struct.pack(">I", len(names.index)) + b"".join(_string(n) for n in names.index)
    out += struct.pack(">I", n_ways) + ways
    out += struct.pack(">I", len(cameras)) + cams
    out += struct.pack(">I", n_turns) + turns
    out += struct.pack(">I", n_areas) + ground
    out += struct.pack(">I", len(data.pois)) + places
    return bytes(out)


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("osm")
    ap.add_argument("--urban", required=True, type=parse_bbox, help="khung coi là khu đông dân cư")
    ap.add_argument("--detail", type=parse_bbox, help="khung giữ cả đường nhỏ không tên; bỏ trống: giữ hết ở mọi nơi")
    ap.add_argument("--towns", type=Path, help="CSV tên thành phố, thị trấn bổ sung (name, lat, lon)")
    ap.add_argument("--cameras", action="append", default=[], help="CSV đã định vị (gnavtools.cameras)")
    ap.add_argument("--note", default="")
    ap.add_argument("--out", required=True)
    args = ap.parse_args(argv)
    cameras = drop_doubtful_twins([c for f in args.cameras for c in read_cameras(Path(f))])
    unsure = sum(1 for c in cameras if c[1] & CAMERA_UNSURE)
    data = osmload.load(args.osm)
    data.ways = select(data.ways, args.detail)
    if args.towns:
        add_towns(data.pois, args.towns)
    blob = build(data, args.urban, cameras, "© OpenStreetMap contributors (ODbL). " + args.note,
                 osmload.load_areas(args.osm))
    Path(args.out).write_bytes(blob)
    print(f"{len(data.ways)} đường, {len(cameras)} camera ({unsure} chưa chắc), {len(data.restrictions)} cấm rẽ, {len(data.pois)} địa điểm, {len(blob) / 1e6:.1f} MB")


if __name__ == "__main__":
    main()
