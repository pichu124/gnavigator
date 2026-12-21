"""Định vị camera trong danh sách công bố theo nút giao, bằng hình học OpenStreetMap.

Danh sách của Công an Hà Nội được công bố dưới dạng ảnh; bước chép ảnh thành CSV làm riêng
(xem data/cameras/README.md). Công cụ này không dùng bộ định vị địa chỉ thương mại: toạ độ
nút giao là nút OSM chung giữa hai đường có tên tương ứng.

    python -m gnavtools.cameras data/cameras/2026-04-01.csv --osm hanoi.osm.pbf --out located.csv
"""

from __future__ import annotations

import argparse
import csv
import re
import unicodedata
from collections import Counter, defaultdict
from dataclasses import dataclass
from pathlib import Path

from . import osmload
from .geo import LonLat, centroid, haversine_m, line_length_m

INPUT_COLUMNS = [
    "site_id", "district", "location", "street_a", "street_b",
    "camera_type", "camera_count", "source", "source_date",
]
# Cột tuỳ chọn: kind = point (mặc định) | line; transcription_note = ghi chú khi chép từ ảnh;
# status = operating (mặc định, đã vận hành) | planned (danh sách dự kiến, chưa xác nhận đã lắp).
OPTIONAL_COLUMNS = ["kind", "transcription_note", "status"]
OUTPUT_COLUMNS = INPUT_COLUMNS + OPTIONAL_COLUMNS + ["site_kind", "lat", "lon", "match", "candidates", "note"]

NAME_KEYS = ("name", "name:vi", "official_name", "alt_name", "old_name", "short_name")
_PREFIXES = ("phố ", "đường ", "pho ", "duong ")
CLUSTER_RADIUS_M = 150.0


_TONE_MARKS = {"\u0300", "\u0301", "\u0303", "\u0309", "\u0323"}
_OPEN_GLIDE = re.compile(r"(?<!q)(oa|oe|uy)$")


def _unify_tone_position(word: str) -> str:
    """Hoà/Hòa, Thuý/Thúy, Nguỵ/Ngụy: hai kiểu đặt dấu thanh cho cùng một chữ.

    Chỉ khác nhau ở vần mở oa, oe, uy (không có qu đứng trước); quy về kiểu dấu ở nguyên âm cuối.
    """
    decomposed = unicodedata.normalize("NFD", word)
    tones = [ch for ch in decomposed if ch in _TONE_MARKS]
    if len(tones) != 1:
        return word
    base = unicodedata.normalize("NFC", "".join(ch for ch in decomposed if ch not in _TONE_MARKS))
    if not _OPEN_GLIDE.search(base):
        return word
    return unicodedata.normalize("NFC", base + tones[0])


def normalize_name(name: str) -> str:
    text = unicodedata.normalize("NFC", name).casefold().strip()
    text = re.sub(r"\s+", " ", text)
    text = " ".join(_unify_tone_position(word) for word in text.split(" "))
    for prefix in _PREFIXES:
        if text.startswith(prefix):
            text = text[len(prefix):]
            break
    return text


class StreetIndex:
    def __init__(self, ways: list[osmload.Way]) -> None:
        self.by_name: dict[str, list[osmload.Way]] = defaultdict(list)
        self.node_coord: dict[int, LonLat] = {}
        for way in ways:
            names: set[str] = set()
            for key in NAME_KEYS:
                for value in way.tags.get(key, "").split(";"):
                    if value.strip():
                        names.add(normalize_name(value))
            for n in names:
                self.by_name[n].append(way)
            for nid, xy in zip(way.node_ids, way.coords):
                self.node_coord[nid] = xy

    def ways(self, name: str) -> list[osmload.Way]:
        return self.by_name.get(normalize_name(name), [])


@dataclass
class Located:
    site_kind: str  # point | line
    lonlat: LonLat | None
    match: str      # exact | clustered | ambiguous | not_found | street_not_found | line | manual
    candidates: int
    note: str = ""


def _clusters(points: list[LonLat]) -> list[list[LonLat]]:
    clusters: list[list[LonLat]] = []
    for p in points:
        for cl in clusters:
            if haversine_m(p, cl[0]) <= CLUSTER_RADIUS_M:
                cl.append(p)
                break
        else:
            clusters.append([p])
    return clusters


def locate(index: StreetIndex, street_a: str, street_b: str, kind: str = "") -> Located:
    """kind="line": camera theo cả tuyến street_a. Mặc định là điểm; điểm chỉ có một tên
    (nút mang tên riêng, mốc) thì trả về "manual" để rà tay."""
    is_line = kind.strip() == "line"
    if not is_line and not street_b.strip():
        return Located("point", None, "manual", 0, "điểm chỉ có một tên; cần rà tay")
    ways_a = index.ways(street_a)
    if not ways_a:
        return Located("line" if is_line else "point", None, "street_not_found", 0, f"không thấy: {street_a}")
    if is_line:
        km = sum(line_length_m(w.coords) for w in ways_a) / 1000
        return Located("line", None, "line", len(ways_a), f"{km:.2f} km đường")
    ways_b = index.ways(street_b)
    if not ways_b:
        return Located("point", None, "street_not_found", 0, f"không thấy: {street_b}")
    nodes_a = {n for w in ways_a for n in w.node_ids}
    shared = sorted({n for w in ways_b for n in w.node_ids} & nodes_a)
    if not shared:
        return Located("point", None, "not_found", 0, "hai đường không có nút chung")
    points = [index.node_coord[n] for n in shared]
    clusters = _clusters(points)
    if len(clusters) > 1:
        return Located("point", None, "ambiguous", len(clusters), f"{len(clusters)} chỗ giao cách nhau > {CLUSTER_RADIUS_M:.0f} m")
    cl = clusters[0]
    return Located("point", centroid(cl), "exact" if len(cl) == 1 else "clustered", len(cl))


def locate_file(in_csv: Path, osm_file: Path, out_csv: Path) -> Counter[str]:
    index = StreetIndex(osmload.load(osm_file).ways)
    counts: Counter[str] = Counter()
    with in_csv.open(encoding="utf-8", newline="") as fin, out_csv.open("w", encoding="utf-8", newline="") as fout:
        reader = csv.DictReader(fin)
        missing = [c for c in INPUT_COLUMNS if c not in (reader.fieldnames or [])]
        if missing:
            raise SystemExit(f"{in_csv}: thiếu cột {missing}")
        writer = csv.DictWriter(fout, fieldnames=OUTPUT_COLUMNS, extrasaction="ignore")
        writer.writeheader()
        for row in reader:
            loc = locate(index, row["street_a"], row.get("street_b") or "", row.get("kind") or "")
            counts[loc.match] += 1
            row.update(
                site_kind=loc.site_kind,
                lat=f"{loc.lonlat[1]:.6f}" if loc.lonlat else "",
                lon=f"{loc.lonlat[0]:.6f}" if loc.lonlat else "",
                match=loc.match,
                candidates=loc.candidates,
                note=loc.note,
            )
            writer.writerow(row)
    return counts


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("csv")
    ap.add_argument("--osm", required=True)
    ap.add_argument("--out", required=True)
    args = ap.parse_args(argv)
    counts = locate_file(Path(args.csv), Path(args.osm), Path(args.out))
    total = sum(counts.values())
    for key, n in counts.most_common():
        print(f"{key}: {n}/{total}")


if __name__ == "__main__":
    main()
