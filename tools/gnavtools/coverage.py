"""Bài thử 7: đo độ phủ dữ liệu miễn phí trong OpenStreetMap ở Hà Nội.

    python -m gnavtools.coverage hanoi.osm.pbf \
        --region "Nội đô=105.74,20.95,105.92,21.10" --region "Hà Nội=105.28,20.56,106.03,21.39" \
        --markdown report.md --json report.json
"""

from __future__ import annotations

import argparse
import json
from collections import defaultdict
from dataclasses import dataclass, field
from pathlib import Path

from . import osmload
from .geo import BBox, in_bbox, line_length_m, parse_bbox
from .speed_rules import Vehicle, classify_road, default_limit, way_maxspeed

CLASS_ORDER = [
    "motorway", "trunk", "primary", "secondary", "tertiary",
    "unclassified", "residential", "living_street", "service",
]


def base_class(highway: str) -> str:
    return highway.removesuffix("_link")


@dataclass
class ClassStats:
    ways: int = 0
    km: float = 0.0
    km_maxspeed: float = 0.0          # có maxspeed là con số
    km_maxspeed_implicit: float = 0.0  # có maxspeed nhưng là giá trị ngầm định (VN:urban...)
    km_named: float = 0.0
    km_oneway: float = 0.0
    km_lanes: float = 0.0
    km_motorcycle_rule: float = 0.0   # có thẻ motorcycle/moped/motor_vehicle
    km_maxspeed_differs: float = 0.0  # maxspeed khác giá trị mặc định cho ô tô, nội đô

    def to_dict(self) -> dict[str, float]:
        return {k: round(v, 2) if isinstance(v, float) else v for k, v in self.__dict__.items()}


@dataclass
class RegionReport:
    name: str
    bbox: BBox | None
    classes: dict[str, ClassStats] = field(default_factory=lambda: defaultdict(ClassStats))
    cameras: dict[str, int] = field(default_factory=lambda: defaultdict(int))
    road_kind_basis: dict[str, float] = field(default_factory=lambda: defaultdict(float))

    def main_total(self) -> ClassStats:
        total = ClassStats()
        for cls, st in self.classes.items():
            if cls in {"motorway", "trunk", "primary", "secondary", "tertiary"}:
                for k, v in st.__dict__.items():
                    setattr(total, k, getattr(total, k) + v)
        return total


def _camera_kind(tags: dict[str, str]) -> str:
    if tags.get("highway") == "speed_camera":
        return "highway=speed_camera"
    if tags.get("enforcement"):
        return f"enforcement={tags['enforcement']}"
    return "man_made=surveillance (giao thông)"


def analyse(data: osmload.OsmData, regions: list[tuple[str, BBox | None]]) -> list[RegionReport]:
    reports = [RegionReport(name, box) for name, box in regions]
    for way in data.ways:
        mid = way.coords[len(way.coords) // 2]
        length_km = line_length_m(way.coords) / 1000
        cls = base_class(way.highway)
        ms = way_maxspeed(way.tags)
        rc = classify_road(way.tags)
        for rep in reports:
            if rep.bbox is not None and not in_bbox(mid, rep.bbox):
                continue
            st = rep.classes[cls]
            st.ways += 1
            st.km += length_km
            if ms is not None and ms.explicit:
                st.km_maxspeed += length_km
                if rc is not None and ms.kmh != default_limit(Vehicle.CAR, True, rc.kind):
                    st.km_maxspeed_differs += length_km
            elif ms is not None:
                st.km_maxspeed_implicit += length_km
            if way.tags.get("name"):
                st.km_named += length_km
            if way.tags.get("oneway", "no") in {"yes", "1", "-1", "true"}:
                st.km_oneway += length_km
            if way.tags.get("lanes"):
                st.km_lanes += length_km
            if any(k in way.tags for k in ("motorcycle", "moped", "motor_vehicle", "motorcar")):
                st.km_motorcycle_rule += length_km
            if rc is not None and cls in {"trunk", "primary", "secondary", "tertiary"}:
                rep.road_kind_basis[f"{rc.kind.value}/{rc.basis}"] += length_km
    for cam in data.cameras:
        for rep in reports:
            if rep.bbox is None or in_bbox(cam.lonlat, rep.bbox):
                rep.cameras[_camera_kind(cam.tags)] += 1
    for rel in data.enforcement_relations:
        for rep in reports:
            if rep.bbox is None:  # quan hệ không có toạ độ đơn giản; chỉ đếm ở vùng không giới hạn
                rep.cameras[f"relation type=enforcement ({rel.get('enforcement', '?')})"] += 1
    return reports


def _pct(part: float, whole: float) -> str:
    return f"{100 * part / whole:.0f}%" if whole else "—"


def to_markdown(reports: list[RegionReport], source_note: str) -> str:
    out = ["# Bài thử 7: độ phủ dữ liệu OpenStreetMap", "", source_note, ""]
    for rep in reports:
        box = "toàn tệp" if rep.bbox is None else ", ".join(f"{v:g}" for v in rep.bbox)
        out += [f"## {rep.name}", "", f"Khung: {box}", ""]
        out += [
            "| Cấp đường | Đoạn | km | maxspeed (số) | maxspeed ngầm định | khác mặc định ô tô nội đô | tên | một chiều | lanes | thẻ cấm/cho xe máy, ô tô |",
            "|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|",
        ]
        rows = [(c, rep.classes[c]) for c in CLASS_ORDER if c in rep.classes]
        rows.append(("**đường chính** (trunk→tertiary)", rep.main_total()))
        for cls, st in rows:
            out.append(
                f"| {cls} | {st.ways} | {st.km:.1f} | {_pct(st.km_maxspeed, st.km)} | "
                f"{_pct(st.km_maxspeed_implicit, st.km)} | {_pct(st.km_maxspeed_differs, st.km_maxspeed)} | "
                f"{_pct(st.km_named, st.km)} | {_pct(st.km_oneway, st.km)} | {_pct(st.km_lanes, st.km)} | "
                f"{_pct(st.km_motorcycle_rule, st.km)} |"
            )
        out += ["", "Cách xếp đường chính vào nhóm tốc độ (km theo kiểu/căn cứ):", ""]
        for key in sorted(rep.road_kind_basis):
            out.append(f"- {key}: {rep.road_kind_basis[key]:.1f} km")
        out += ["", "Camera đã gắn thẻ trong OSM:", ""]
        if rep.cameras:
            for key in sorted(rep.cameras):
                out.append(f"- {key}: {rep.cameras[key]}")
        else:
            out.append("- không có")
        out.append("")
    return "\n".join(out)


def to_json(reports: list[RegionReport]) -> dict:
    return {
        rep.name: {
            "bbox": rep.bbox,
            "classes": {c: st.to_dict() for c, st in rep.classes.items()},
            "main_total": rep.main_total().to_dict(),
            "cameras": dict(rep.cameras),
            "road_kind_basis_km": {k: round(v, 2) for k, v in rep.road_kind_basis.items()},
        }
        for rep in reports
    }


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("osm_file")
    ap.add_argument("--region", action="append", default=[], help='"Tên=min_lon,min_lat,max_lon,max_lat"')
    ap.add_argument("--source-note", default="")
    ap.add_argument("--markdown")
    ap.add_argument("--json")
    args = ap.parse_args(argv)

    regions: list[tuple[str, BBox | None]] = []
    for spec in args.region:
        name, _, box = spec.partition("=")
        regions.append((name, parse_bbox(box)))
    if not regions:
        regions.append(("Toàn tệp", None))

    reports = analyse(osmload.load(args.osm_file), regions)
    md = to_markdown(reports, args.source_note)
    if args.markdown:
        Path(args.markdown).write_text(md, encoding="utf-8")
    else:
        print(md)
    if args.json:
        Path(args.json).write_text(json.dumps(to_json(reports), ensure_ascii=False, indent=2), encoding="utf-8")


if __name__ == "__main__":
    main()
