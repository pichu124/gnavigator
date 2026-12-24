"""Liệt kê các tuyến cao tốc mà thẻ OSM đang cho xe máy đi, kèm đúng thẻ nào cho phép.

Dùng: python tools/expressway_report.py cao-toc.osm.pbf
Tệp vào nên lọc trước: osmium tags-filter … w/highway=motorway,motorway_link w/motorroad=yes
"""

from __future__ import annotations

import sys
from collections import defaultdict

from gnavtools import osmload
from gnavtools.geo import line_length_m
from gnavtools.roadsdb import access
from gnavtools.speed_rules import Vehicle

NORTH_LAT = 19.85  # app chỉ có đường từ Thanh Hoá trở ra
KEYS = ("motorcycle", "motor_vehicle", "vehicle", "access", "motorroad")


def main(path: str) -> None:
    km: dict[tuple[str, str], float] = defaultdict(float)
    closed = 0.0
    for w in osmload.load(path).ways:
        if not w.highway.startswith("motorway") and w.tags.get("motorroad") != "yes":
            continue
        if w.coords[0][1] < NORTH_LAT:
            continue
        length = line_length_m(w.coords) / 1000
        if not access(w.tags, Vehicle.MOTORCYCLE):
            closed += length
            continue
        name = w.tags.get("name") or w.tags.get("ref") or "(không tên)"
        if w.highway.endswith("_link"):
            name = "nhánh"
        km[name, " ".join(f"{k}={w.tags[k]}" for k in KEYS if k in w.tags)] += length
    print(f"Cấm xe máy: {closed:.0f} km; mở cho xe máy: {sum(km.values()):.0f} km")
    for (name, tags), length in sorted(km.items(), key=lambda t: -t[1])[:45]:
        print(f"{length:.1f} km | {name} | {tags}")


if __name__ == "__main__":
    main(sys.argv[1])
