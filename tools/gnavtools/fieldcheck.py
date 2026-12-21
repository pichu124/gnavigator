"""Chọn các tuyến đường để Bình kiểm tra biển giới hạn tốc độ ngoài thực địa (bài thử 7).

Gộp các đoạn OSM cùng tên trong khung nội đô thành một tuyến, rồi chọn theo ba nhóm:

- ``khac``: OSM có maxspeed là con số và khác mặc định theo Thông tư 38 (xe mô tô, trong đô thị).
  Đây là chỗ cần biết ai đúng.
- ``khop``: OSM có maxspeed bằng mặc định; để kiểm chứng chéo.
- ``thieu``: đường chính dài nhất chưa có maxspeed.

    python -m gnavtools.fieldcheck hanoi.osm.pbf --bbox 105.74,20.95,105.92,21.10 --out fieldcheck.csv
"""

from __future__ import annotations

import argparse
import csv
from collections import defaultdict
from dataclasses import dataclass, field
from pathlib import Path

from . import osmload
from .cameras import normalize_name
from .geo import BBox, in_bbox, line_length_m, parse_bbox
from .speed_rules import RoadKind, Vehicle, classify_road, default_limit, way_maxspeed

GROUP_QUOTA = {"khac": 8, "khop": 6, "thieu": 6}
MIN_LENGTH_M = 400.0
# Mức ưu tiên khi chọn trong nhóm: đường cấp cao trước, rồi dài trước.
_RANK = {"trunk": 0, "primary": 1, "secondary": 2, "tertiary": 3}

COLUMNS = [
    "stt", "nhom", "ten", "cap_duong", "dai_km", "osm_maxspeed", "mac_dinh_mo_to", "mac_dinh_o_to",
    "loai_duong", "lat", "lon", "ban_do", "osm_way",
    # Bình điền khi đi kiểm tra:
    "bien_thay_km_h", "bien_rieng_theo_loai_xe", "vi_tri_bien", "ngay", "ghi_chu",
]


@dataclass
class Route:
    name: str
    ways: list[osmload.Way] = field(default_factory=list)

    @property
    def length_m(self) -> float:
        return sum(line_length_m(w.coords) for w in self.ways)

    @property
    def top_highway(self) -> str:
        return min((w.highway.split("_")[0] for w in self.ways), key=lambda h: _RANK.get(h, 9))

    def maxspeeds(self) -> list[int]:
        values = {ms.kmh for w in self.ways if (ms := way_maxspeed(w.tags)) and ms.kmh is not None}
        return sorted(values)

    def kind(self) -> RoadKind:
        # Tuyến coi là đường đôi khi phần lớn chiều dài là đường đôi theo thẻ.
        dual = sum(line_length_m(w.coords) for w in self.ways
                   if (rc := classify_road(w.tags)) and rc.kind is RoadKind.DUAL)
        return RoadKind.DUAL if dual >= self.length_m / 2 else RoadKind.SINGLE

    def sample_point(self) -> tuple[float, float, int]:
        """Điểm giữa đoạn dài nhất: (lat, lon, way id)."""
        w = max(self.ways, key=lambda x: line_length_m(x.coords))
        lon, lat = w.coords[len(w.coords) // 2]
        return lat, lon, w.id


def build_routes(data: osmload.OsmData, bbox: BBox | None) -> list[Route]:
    routes: dict[str, Route] = defaultdict(lambda: Route(""))
    for w in data.ways:
        base = w.highway.split("_")[0]
        if base not in _RANK or w.highway.endswith("_link"):
            continue
        name = w.tags.get("name")
        if not name or len(w.coords) < 2:
            continue
        if bbox is not None and not any(in_bbox(c, bbox) for c in w.coords):
            continue
        key = normalize_name(name)
        r = routes[key]
        if not r.name:
            r.name = name
        r.ways.append(w)
    return [r for r in routes.values() if r.length_m >= MIN_LENGTH_M]


def group_of(route: Route) -> str:
    speeds = route.maxspeeds()
    if not speeds:
        return "thieu"
    default = default_limit(Vehicle.MOTORCYCLE, True, route.kind())
    return "khop" if speeds == [default] else "khac"


def select(routes: list[Route], quota: dict[str, int] = GROUP_QUOTA) -> list[tuple[str, Route]]:
    by_group: dict[str, list[Route]] = defaultdict(list)
    for r in routes:
        by_group[group_of(r)].append(r)
    picked: list[tuple[str, Route]] = []
    for group, n in quota.items():
        ranked = sorted(by_group[group], key=lambda r: (_RANK.get(r.top_highway, 9), -r.length_m, r.name))
        picked += [(group, r) for r in ranked[:n]]
    return picked


def rows(picked: list[tuple[str, Route]]) -> list[dict[str, str]]:
    out = []
    for i, (group, r) in enumerate(picked, 1):
        kind = r.kind()
        lat, lon, way_id = r.sample_point()
        out.append({
            "stt": str(i),
            "nhom": group,
            "ten": r.name,
            "cap_duong": r.top_highway,
            "dai_km": f"{r.length_m / 1000:.1f}",
            "osm_maxspeed": "/".join(str(v) for v in r.maxspeeds()),
            "mac_dinh_mo_to": str(default_limit(Vehicle.MOTORCYCLE, True, kind)),
            "mac_dinh_o_to": str(default_limit(Vehicle.CAR, True, kind)),
            "loai_duong": "đường đôi" if kind is RoadKind.DUAL else "đường thường",
            "lat": f"{lat:.6f}",
            "lon": f"{lon:.6f}",
            "ban_do": f"https://www.openstreetmap.org/?mlat={lat:.6f}&mlon={lon:.6f}#map=17/{lat:.6f}/{lon:.6f}",
            "osm_way": f"https://www.openstreetmap.org/way/{way_id}",
        })
    return out


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("osm")
    ap.add_argument("--bbox", type=parse_bbox, default=None)
    ap.add_argument("--out", required=True)
    args = ap.parse_args(argv)
    data = osmload.load(Path(args.osm))
    picked = rows(select(build_routes(data, args.bbox)))
    with open(args.out, "w", encoding="utf-8", newline="") as f:
        w = csv.DictWriter(f, fieldnames=COLUMNS, lineterminator="\n")
        w.writeheader()
        w.writerows(picked)
    for r in picked:
        print(f"{r['stt']:>2} {r['nhom']:<5} {r['ten']} ({r['cap_duong']}, {r['dai_km']} km, {r['loai_duong']}) "
              f"OSM {r['osm_maxspeed'] or '-'} / mặc định {r['mac_dinh_mo_to']}/{r['mac_dinh_o_to']} "
              f"@ {r['lat']},{r['lon']}")


if __name__ == "__main__":
    main()
