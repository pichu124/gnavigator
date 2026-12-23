"""Dựng roads.bin: đường, giới hạn tốc độ và camera Hà Nội cho app điện thoại.

    python -m gnavtools.roadsdb osm/hanoi.osm.pbf --urban 105.74,20.95,105.92,21.10 \
        --cameras osm/cameras/2026-04-01-located.csv --note "mốc dữ liệu ..." --out roads.bin

Định dạng (số nguyên big-endian; đọc bằng android/app/.../safety/RoadData.kt):
    "GNRD", u16 phiên bản, chuỗi ghi chú nguồn
    u32 số tên, mỗi tên là một chuỗi (tên 0 là chuỗi rỗng)
    u32 số đường, mỗi đường:
        u32 tên, u8 cờ, i8 tầng,
        u8 x 4 giới hạn (ô tô xuôi, ô tô ngược, xe máy xuôi, xe máy ngược), u8 x 2 độ tin cậy (ô tô, xe máy),
        u16 số điểm, i32 lat, i32 lon (độ x 1e6), rồi (i16 dlat, i16 dlon) cho các điểm sau
    u32 số camera, mỗi camera: i32 lat, i32 lon, u8 loại (0 phạt nguội, 1 đo tốc độ), u32 tên
Chuỗi: u16 độ dài byte + UTF-8.

Độ tin cậy: 0 không rõ (giới hạn 0), 1 mặc định theo Thông tư 38, 2 thẻ maxspeed của OSM.
"""

from __future__ import annotations

import argparse
import csv
import struct
from dataclasses import dataclass
from pathlib import Path

from . import osmload
from .cameras import LOCATED
from .geo import BBox, LonLat, in_bbox, parse_bbox
from .speed_rules import Vehicle, classify_road, default_limit, parse_maxspeed

MAGIC = b"GNRD"
VERSION = 1

ONEWAY, NO_MOTORCYCLE, NO_CAR, MINOR = 1, 2, 4, 8  # MINOR: đường nội bộ, lối vào
ALLOWED = {"yes", "designated", "permissive", "destination", "delivery", "customers", "private"}
MAX_DELTA = 32_767
MOTORCYCLE_MAX = 70


@dataclass
class Limits:
    forward: int
    backward: int
    confidence: int


def access(tags: dict[str, str], vehicle: Vehicle) -> bool:
    """Xe có được đi không: thẻ riêng nhất thắng (motorcycle > motor_vehicle > vehicle > access)."""
    own = "motorcycle" if vehicle is Vehicle.MOTORCYCLE else "motorcar"
    for key in (own, "motor_vehicle", "vehicle", "access"):
        value = tags.get(key)
        if value == "no":
            return False
        if value in ALLOWED:
            return True
    if vehicle is Vehicle.MOTORCYCLE:
        # Đường cao tốc và đường trên cao dành cho ô tô: cấm xe máy nếu không có thẻ nói khác.
        return not tags.get("highway", "").startswith("motorway") and tags.get("motorroad") != "yes"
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


class Names:
    def __init__(self) -> None:
        self.index = {"": 0}

    def add(self, name: str) -> int:
        return self.index.setdefault(name, len(self.index))


def read_cameras(path: Path) -> list[tuple[LonLat, int, str]]:
    """Chỉ lấy điểm đã định vị được và đã vận hành (bỏ danh sách dự kiến)."""
    out = []
    with path.open(encoding="utf-8", newline="") as f:
        for row in csv.DictReader(f):
            if row["match"] not in LOCATED or not row["lat"] or row.get("status") == "planned":
                continue
            kind = 1 if "tốc độ" in (row.get("camera_type") or "") else 0
            out.append(((float(row["lon"]), float(row["lat"])), kind, row["location"]))
    return out


def build(data: osmload.OsmData, urban: BBox, cameras: list[tuple[LonLat, int, str]], note: str) -> bytes:
    names = Names()
    ways = bytearray()
    n_ways = 0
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
        in_urban = in_bbox(w.coords[len(w.coords) // 2], urban)
        car, moto = limits(tags, Vehicle.CAR, in_urban), limits(tags, Vehicle.MOTORCYCLE, in_urban)
        if reverse:
            car.forward, car.backward = car.backward, car.forward
            moto.forward, moto.backward = moto.backward, moto.forward
        layer = _int(tags.get("layer")) or (1 if tags.get("bridge", "no") != "no" else 0)
        ways += struct.pack(">IBb6BH", names.add(tags.get("name", "")), flags, layer, car.forward, car.backward,
                            moto.forward, moto.backward, car.confidence, moto.confidence, len(points))
        ways += struct.pack(">ii", *points[0])
        for (a, b), (c, d) in zip(points, points[1:]):
            ways += struct.pack(">hh", c - a, d - b)
        n_ways += 1
    cams = bytearray()
    for lonlat, kind, name in cameras:
        cams += struct.pack(">iiBI", *_e6(lonlat), kind, names.add(name))
    out = bytearray(MAGIC + struct.pack(">H", VERSION) + _string(note))
    out += struct.pack(">I", len(names.index)) + b"".join(_string(n) for n in names.index)
    out += struct.pack(">I", n_ways) + ways
    out += struct.pack(">I", len(cameras)) + cams
    return bytes(out)


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("osm")
    ap.add_argument("--urban", required=True, type=parse_bbox, help="khung coi là khu đông dân cư")
    ap.add_argument("--cameras", action="append", default=[], help="CSV đã định vị (gnavtools.cameras)")
    ap.add_argument("--note", default="")
    ap.add_argument("--out", required=True)
    args = ap.parse_args(argv)
    cameras = [c for f in args.cameras for c in read_cameras(Path(f))]
    data = osmload.load(args.osm)
    blob = build(data, args.urban, cameras, "© OpenStreetMap contributors (ODbL). " + args.note)
    Path(args.out).write_bytes(blob)
    print(f"{len(data.ways)} đường, {len(cameras)} camera, {len(blob) / 1e6:.1f} MB")


if __name__ == "__main__":
    main()
