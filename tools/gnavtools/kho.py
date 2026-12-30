"""Kho biển báo và camera: gom mọi nguồn được phép vào một bảng, mỗi dòng giữ nguồn, ngày và độ tin cậy.

    python -m gnavtools.kho osm/north.osm.pbf --cameras osm/cameras/hanoi-2026-04-01.csv \
        --more-cameras data/cameras/vn-road-data/2026-12-27.csv --spots data/enforcement/2026-12.csv \
        --signs data/signs/kartaview.csv --note "mốc dữ liệu ..." --out kho

Kết quả trong thư mục --out:
    kho.sqlite    bảng `diem` (biển, camera, đèn, chỗ hay phạt) và `duong` (mỗi tên đường: mức đã biết, km còn thiếu)
    kho.geojson   biển, camera và chỗ hay phạt, mở được bằng geojson.io hoặc QGIS
    tom-tat.md    số đếm

Độ tin cậy: 3 cơ quan công bố; 2 người ghi vào OSM, hoặc máy đọc ảnh mà nhiều ảnh cùng thấy; 1 chưa chắc.
"""

from __future__ import annotations

import argparse
import csv
import json
import re
import sqlite3
from collections import Counter
from dataclasses import astuple, dataclass, field, fields
from pathlib import Path

import osmium

from .cameras import LOCATED
from .geo import haversine_m, line_length_m
from .osmload import MAIN_HIGHWAYS, VEHICLE_HIGHWAYS, traffic_camera
from .roadsdb import CAMERA_TWIN_M
from .speed_rules import way_maxspeed

ATTRIBUTION = "© OpenStreetMap contributors (ODbL); vn-road-data (ODbL); © Grab and KartaView Contributors (CC BY-SA 4.0)"
# Kho này nuôi app dẫn đường, nên chỉ nhận ảnh có giấy phép cho phép. Mapillary cấm dùng với dẫn đường thời gian thực.
PHOTO_SOURCES = {"KartaView", "Panoramax", "Tự quay"}
SPEED = "giới hạn tốc độ"
# Số hiệu theo QCVN 41, bỏ chữ cái đầu nhóm nếu người ghi không nêu (VN:102).
SIGNS = {"P.102": "cấm đi ngược chiều", "P.123a": "cấm rẽ trái", "P.123b": "cấm rẽ phải", "P.124": "cấm quay đầu", "P.125": "cấm vượt",
         "P.127": SPEED, "P.130": "cấm dừng và đỗ", "P.131": "cấm đỗ", "DP.134": "hết giới hạn tốc độ", "DP.135": "hết mọi lệnh cấm",
         "R.303": "vòng xuyến", "R.420": "bắt đầu khu đông dân cư", "R.421": "hết khu đông dân cư"}
WORDS = {"maxspeed": SPEED, "city_limit": "bắt đầu khu đông dân cư", "stop": "dừng lại", "give_way": "nhường đường", "hazard": "cảnh báo nguy hiểm",
         "maxheight": "hạn chế chiều cao", "maxweight": "hạn chế tải trọng", "overtaking": "cấm vượt"}
GROUPS = {"P": "biển cấm khác", "DP": "biển hết cấm khác", "W": "cảnh báo nguy hiểm", "R": "biển hiệu lệnh khác", "I": "biển chỉ dẫn", "S": "biển phụ"}
_CODE = re.compile(r"^(?:VN:)?(DP|[PWRIS])?\.?(\d{3})([a-z])?(?:\[(\d+)\])?")
COMPASS = {"N": 0.0, "NE": 45.0, "E": 90.0, "SE": 135.0, "S": 180.0, "SW": 225.0, "W": 270.0, "NW": 315.0}


@dataclass
class Item:
    kind: str  # biển | camera | đèn | chỗ hay phạt
    type: str
    value: int | None
    lat: float
    lon: float
    heading: float | None
    road: str
    source: str
    source_date: str
    confidence: int
    ref: str
    note: str = ""


@dataclass
class Road:
    known_km: float = 0.0
    missing_km: float = 0.0
    limits: set[int] = field(default_factory=set)
    main: bool = False


def _number(text: str | None) -> int | None:
    m = re.match(r"\s*(\d+)", text or "")
    return int(m.group(1)) if m else None


def _heading(text: str | None) -> float | None:
    if text in COMPASS:
        return COMPASS[text]
    try:
        return float(text) % 360 if text else None
    except ValueError:
        return None


def decode_sign(tags: dict[str, str]) -> tuple[str, int | None]:
    raw = tags.get("traffic_sign", "").split(";")[0].split(",")[0].strip()
    kind, value = "", None
    m = _CODE.match(raw)
    if m:
        group, number, letter, inner = m.groups()
        value = _number(inner)
        full = f"{group or 'P'}.{number}"
        kind = SIGNS.get(full + (letter or "")) or SIGNS.get(full) or GROUPS[group or "P"]
    else:
        kind = WORDS.get(raw, "")
    if not kind and _number(tags.get("maxspeed")):
        kind = SPEED
    if kind == SPEED:
        value = value or _number(tags.get("maxspeed"))
        only = _number(tags.get("maxspeed:motorcycle"))
        return (kind, value) if value or not only else (kind + " xe máy", only)
    return kind or "chưa rõ loại", None


def _item(o, tags: dict[str, str], road: str) -> Item | None:
    common = dict(lat=round(o.location.lat, 6), lon=round(o.location.lon, 6), heading=_heading(tags.get("direction") or tags.get("camera:direction")),
                  road=road, source="OpenStreetMap", source_date=o.timestamp.date().isoformat(), ref=f"node/{o.id}")
    camera = traffic_camera(tags)
    if camera:
        return Item("camera", camera, _number(tags.get("maxspeed")), confidence=2, note=tags.get("name", ""), **common)
    if "traffic_sign" in tags:
        kind, value = decode_sign(tags)
        raw = tags["traffic_sign"]
        return Item("biển", kind, value, confidence=1 if kind == "chưa rõ loại" else 2, note="" if raw == "yes" else raw, **common)
    if tags.get("highway") == "traffic_signals":
        return Item("đèn", "đèn giao thông", None, confidence=2, **common)
    return None


def from_osm(path: str | Path) -> tuple[list[Item], dict[str, Road]]:
    """Biển, đèn, camera ghi trong OSM, và bảng đường có tên với phần đã biết, còn thiếu giới hạn tốc độ."""
    road_of: dict[int, str] = {}
    roads: dict[str, Road] = {}
    for w in osmium.FileProcessor(str(path)).with_locations():
        if not w.is_way() or w.tags.get("highway") not in VEHICLE_HIGHWAYS:
            continue
        name = w.tags.get("name") or w.tags.get("ref") or ""
        for n in w.nodes:
            if name:
                road_of.setdefault(n.ref, name)
        coords = [(n.location.lon, n.location.lat) for n in w.nodes if n.location.valid()]
        if not name or len(coords) < 2:
            continue
        road = roads.setdefault(name, Road())
        road.main |= w.tags["highway"] in MAIN_HIGHWAYS
        ms = way_maxspeed({t.k: t.v for t in w.tags})
        km = line_length_m(coords) / 1000
        if ms and ms.kmh:
            road.known_km += km
            road.limits.add(ms.kmh)
        else:
            road.missing_km += km
    items = []
    for n in osmium.FileProcessor(str(path), osmium.osm.NODE).with_filter(osmium.filter.EmptyTagFilter()):
        item = _item(n, {t.k: t.v for t in n.tags}, road_of.get(n.id, ""))
        if item:
            items.append(item)
    return items, roads


def _rows(path: Path) -> list[dict[str, str]]:
    with path.open(encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f))


def from_cameras(path: Path) -> list[Item]:
    doubt = {"planned": "dự kiến", "unsure": "vị trí hoặc thời gian chưa chắc"}
    return [Item("camera", r["camera_type"] if "tốc độ" in r["camera_type"] or "đèn" in r["camera_type"] else "phạt nguội", None, float(r["lat"]), float(r["lon"]),
                 _heading(r.get("heading")), r["location"], r["source"], r["source_date"], 1 if r.get("status") in doubt else 3,
                 f"{path.parent.name}/{path.stem}#{r['site_id']}", doubt.get(r.get("status", ""), ""))
            for r in _rows(path) if r["match"] in LOCATED and r["lat"]]


def fill_gaps(have: list[Item], more: list[Item]) -> list[Item]:
    """Thêm từ danh sách thứ hai những điểm mà trong 60 m chưa có điểm nào của danh sách thứ nhất."""
    return have + [m for m in more if all(haversine_m((m.lon, m.lat), (h.lon, h.lat)) > CAMERA_TWIN_M for h in have)]


def from_spots(path: Path) -> list[Item]:
    return [Item("chỗ hay phạt", r["violation"], None, float(r["lat"]), float(r["lon"]), None, " ".join(filter(None, (r["location"], r["km"]))),
                 r["source"], r["source_date"], int(r["confidence"]), f"{path.stem}#{n}", r["note"])
            for n, r in enumerate(_rows(path), 2) if r["lat"]]


def from_signs(path: Path) -> list[Item]:
    """Biển máy đọc từ ảnh đường phố."""
    out = []
    for r in _rows(path):
        if r["source"] not in PHOTO_SOURCES:
            raise ValueError(f"{path}: nguồn {r['source']!r} không được dùng cho kho của app (chỉ nhận {', '.join(sorted(PHOTO_SOURCES))})")
        out.append(Item("biển", r["type"], _number(r["value"]), float(r["lat"]), float(r["lon"]), _heading(r["heading"]), r.get("road", ""),
                        r["source"], r["source_date"], int(r["confidence"]), r["ref"], r.get("note", "")))
    return out


def summary(items: list[Item], roads: dict[str, Road], note: str) -> str:
    lines = [f"# Kho biển báo và camera\n\n{note}\n\n| Loại | Chi tiết | Nguồn | Số điểm |\n|---|---|---|---:|"]
    short = Counter((i.kind, i.type, i.source.split(":")[0].split(",")[0]) for i in items)
    lines += [f"| {k} | {t} | {s} | {n} |" for (k, t, s), n in sorted(short.items(), key=lambda x: (x[0][0], -x[1]))]
    main = [r for r in roads.values() if r.main]
    lines.append(f"\nĐường chính có tên: đã biết giới hạn {sum(r.known_km for r in main):.0f} km, còn thiếu {sum(r.missing_km for r in main):.0f} km.")
    return "\n".join(lines) + "\n"


def write(items: list[Item], roads: dict[str, Road], out: Path, note: str) -> None:
    out.mkdir(parents=True, exist_ok=True)
    (out / "kho.sqlite").unlink(missing_ok=True)
    db = sqlite3.connect(out / "kho.sqlite")
    db.execute("create table thong_tin (khoa text, gia_tri text)")
    db.executemany("insert into thong_tin values (?, ?)", [("ghi_cong", ATTRIBUTION), ("ghi_chu", note)])
    db.execute("create table diem (nhom text, loai text, gia_tri integer, lat real, lon real, huong real, duong text, nguon text, ngay text, tin_cay integer, ma text, ghi_chu text)")
    db.executemany(f"insert into diem values ({','.join('?' * len(fields(Item)))})", map(astuple, items))
    db.execute("create table duong (ten text, duong_chinh integer, da_biet_km real, thieu_km real, cac_muc text)")
    db.executemany("insert into duong values (?, ?, ?, ?, ?)",
                   [(n, int(r.main), round(r.known_km, 3), round(r.missing_km, 3), " ".join(map(str, sorted(r.limits)))) for n, r in sorted(roads.items())])
    db.execute("create index theo_cho on diem (lat, lon)")
    db.commit()
    db.close()
    geo = {"type": "FeatureCollection", "attribution": ATTRIBUTION, "features": [
        {"type": "Feature", "geometry": {"type": "Point", "coordinates": [i.lon, i.lat]},
         "properties": {f.name: getattr(i, f.name) for f in fields(Item) if f.name not in ("lat", "lon") and getattr(i, f.name) not in (None, "")}}
        for i in items if i.kind != "đèn"]}
    (out / "kho.geojson").write_text(json.dumps(geo, ensure_ascii=False), encoding="utf-8")
    (out / "tom-tat.md").write_text(summary(items, roads, note), encoding="utf-8")


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("osm")
    ap.add_argument("--cameras", type=Path, action="append", default=[], help="CSV camera đã có toạ độ")
    ap.add_argument("--more-cameras", type=Path, action="append", default=[], help="CSV camera chỉ thêm chỗ còn thiếu")
    ap.add_argument("--spots", type=Path, action="append", default=[], help="CSV chỗ hay phạt (data/enforcement)")
    ap.add_argument("--signs", type=Path, action="append", default=[], help="CSV biển đọc từ ảnh (data/signs)")
    ap.add_argument("--note", default="")
    ap.add_argument("--out", required=True, type=Path)
    args = ap.parse_args(argv)
    items, roads = from_osm(args.osm)
    items += fill_gaps([i for f in args.cameras for i in from_cameras(f)], [i for f in args.more_cameras for i in from_cameras(f)])
    for read, files in ((from_spots, args.spots), (from_signs, args.signs)):
        items += [i for f in files for i in read(f)]
    write(items, roads, args.out, args.note)
    print(summary(items, roads, args.note))


if __name__ == "__main__":
    main()
