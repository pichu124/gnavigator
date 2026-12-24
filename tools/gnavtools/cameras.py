"""Định vị camera trong danh sách công bố theo nút giao, bằng hình học OpenStreetMap.

Danh sách của Công an Hà Nội được công bố dưới dạng ảnh; bước chép ảnh thành CSV làm riêng
(xem data/cameras/README.md). Công cụ này không dùng bộ định vị địa chỉ thương mại: toạ độ
nút giao là nút OSM chung giữa hai đường có tên tương ứng.

    python -m gnavtools.cameras data/cameras/2026-04-01.csv --osm hanoi.osm.pbf --out located.csv
"""

from __future__ import annotations

import argparse
import csv
import math
import re
import unicodedata
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from pathlib import Path

from . import osmload
from .geo import LonLat, centroid, haversine_m, line_length_m

INPUT_COLUMNS = [
    "site_id", "district", "location", "street_a", "street_b",
    "camera_type", "camera_count", "source", "source_date",
]
# Cột tuỳ chọn: kind = point (mặc định) | line; transcription_note = ghi chú khi chép từ ảnh;
# status = operating (mặc định, đã vận hành) | planned (danh sách dự kiến, chưa xác nhận đã lắp)
#          | unsure (đã vận hành nhưng vị trí chỉ ước được).
# lat, lon = toạ độ đọc tay trên bản đồ OSM, lý do ghi trong transcription_note; có thì dùng luôn.
OPTIONAL_COLUMNS = ["kind", "transcription_note", "status"]
OUTPUT_COLUMNS = INPUT_COLUMNS + OPTIONAL_COLUMNS + ["site_kind", "lat", "lon", "match", "candidates", "note"]

NAME_KEYS = ("name", "name:vi", "official_name", "alt_name", "old_name", "short_name")
_PREFIXES = ("phố ", "đường ", "pho ", "duong ")
CLUSTER_RADIUS_M = 150.0
# Hai đường không chung nút nhưng đi sát nhau trong khoảng này coi là giao nhau (nút giao có đảo, nhánh rẽ).
NEAR_M = 40.0
# Mốc phải nằm trong khoảng này tính tới đường street_a.
LANDMARK_MAX_M = 300.0
# Bước chọn theo lân cận: số điểm lân cận lấy làm mốc, khoảng cách tối đa tới mốc.
NEIGHBORS = 4
NEIGHBOR_MAX_M = 3000.0
LOCATED = {"exact", "clustered", "near", "landmark", "by_neighbors", "fixed", "line"}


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
    # "Tỉnh lộ 360" và "Đường tỉnh 360" là một.
    return re.sub(r"^tỉnh lộ (?=\d)", "tỉnh ", text)


_REF = re.compile(r"(QL|ĐT|DT|TL)\s*\.?\s*(\d+\w*)", re.IGNORECASE)


def ref_names(ref: str) -> set[str]:
    """Tên gọi suy từ số hiệu đường: QL32 → quốc lộ 32; ĐT.419 → tỉnh 419, và 419 (danh sách hay viết "Đường 419")."""
    names: set[str] = set()
    for part in ref.split(";"):
        m = _REF.fullmatch(part.strip())
        if m:
            number = m.group(2).casefold()
            names |= {f"quốc lộ {number}"} if m.group(1).upper() == "QL" else {f"tỉnh {number}", number}
    return names


class StreetIndex:
    def __init__(self, ways: list[osmload.Way], pois: list[osmload.Point] | None = None) -> None:
        self.by_name: dict[str, list[osmload.Way]] = defaultdict(list)
        self.by_ref: dict[str, list[osmload.Way]] = defaultdict(list)
        self.node_coord: dict[int, LonLat] = {}
        self.pois: list[tuple[str, osmload.Point]] = [
            (normalize_name(p.tags["name"]), p) for p in (pois or []) if p.tags.get("name")
        ]
        for way in ways:
            names: set[str] = set()
            for key in NAME_KEYS:
                for value in way.tags.get(key, "").split(";"):
                    if value.strip():
                        names.add(normalize_name(value))
                        # "Phố Lương Khánh Thiện (Phố Ga)": danh sách chỉ viết phần trước ngoặc.
                        names.add(normalize_name(re.sub(r"\s*\([^)]*\)$", "", value.strip())))
            for n in names:
                self.by_name[n].append(way)
            for n in ref_names(way.tags.get("ref", "")) - names:
                self.by_ref[n].append(way)
            for nid, xy in zip(way.node_ids, way.coords):
                self.node_coord[nid] = xy

    def ways(self, name: str, with_ref: bool = False) -> list[osmload.Way]:
        key = normalize_name(name)
        found = self.by_name.get(key, [])
        return found + self.by_ref.get(key, []) if with_ref or not found else found


@dataclass
class Located:
    site_kind: str  # point | line
    lonlat: LonLat | None
    # fixed | exact | clustered | near | landmark | by_neighbors | ambiguous | not_found | street_not_found | line | manual
    match: str
    candidates: int
    note: str = ""
    # Các vị trí có thể khi chưa chọn được (ambiguous); bước chọn theo điểm lân cận dùng tới.
    options: list[LonLat] = field(default_factory=list)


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
    loc = _crossing(index, ways_a, ways_b)
    if loc.match == "not_found":
        # Tên trên bản đồ chỉ phủ một đoạn; phần còn lại nhận ra theo số hiệu đường.
        loc = _crossing(index, index.ways(street_a, True), index.ways(street_b, True))
    return loc


def _crossing(index: StreetIndex, ways_a: list[osmload.Way], ways_b: list[osmload.Way]) -> Located:
    nodes_a = {n for w in ways_a for n in w.node_ids}
    shared = sorted({n for w in ways_b for n in w.node_ids} & nodes_a)
    if not shared:
        near = _near_points(ways_a, ways_b)
        if not near:
            return Located("point", None, "not_found", 0, "hai đường không có nút chung")
        clusters = _clusters(near)
        if len(clusters) > 1:
            return Located("point", None, "ambiguous", len(clusters),
                           f"{len(clusters)} chỗ hai đường đi sát nhau, cách nhau > {CLUSTER_RADIUS_M:.0f} m",
                           [centroid(c) for c in clusters])
        return Located("point", centroid(clusters[0]), "near", len(clusters[0]),
                       f"không chung nút; hai đường cách nhau dưới {NEAR_M:.0f} m")
    points = [index.node_coord[n] for n in shared]
    clusters = _clusters(points)
    if len(clusters) > 1:
        return Located("point", None, "ambiguous", len(clusters),
                       f"{len(clusters)} chỗ giao cách nhau > {CLUSTER_RADIUS_M:.0f} m",
                       [centroid(c) for c in clusters])
    cl = clusters[0]
    return Located("point", centroid(cl), "exact" if len(cl) == 1 else "clustered", len(cl))


def _project(p: LonLat, a: LonLat, b: LonLat) -> LonLat:
    """Điểm gần p nhất trên đoạn ab (phép chiếu phẳng cục bộ, đủ chính xác ở vài trăm mét)."""
    k = math.cos(math.radians(p[1]))
    ax, ay, bx, by, px, py = a[0] * k, a[1], b[0] * k, b[1], p[0] * k, p[1]
    dx, dy = bx - ax, by - ay
    d2 = dx * dx + dy * dy
    t = 0.0 if d2 == 0 else max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / d2))
    return ((ax + t * dx) / k, ay + t * dy)


def _segments(ways: list[osmload.Way]) -> list[tuple[LonLat, LonLat]]:
    return [(w.coords[i], w.coords[i + 1]) for w in ways for i in range(len(w.coords) - 1)]


class _SegmentGrid:
    CELL = 0.001  # độ, khoảng 100 m

    def __init__(self, segs: list[tuple[LonLat, LonLat]]) -> None:
        self.cells: dict[tuple[int, int], list[tuple[LonLat, LonLat]]] = defaultdict(list)
        c = self.CELL
        for a, b in segs:
            for x in range(int(min(a[0], b[0]) / c) - 1, int(max(a[0], b[0]) / c) + 2):
                for y in range(int(min(a[1], b[1]) / c) - 1, int(max(a[1], b[1]) / c) + 2):
                    self.cells[(x, y)].append((a, b))

    def nearest(self, p: LonLat) -> tuple[LonLat, float] | None:
        cands = self.cells.get((int(p[0] / self.CELL), int(p[1] / self.CELL)), [])
        best: tuple[LonLat, float] | None = None
        for a, b in cands:
            q = _project(p, a, b)
            d = haversine_m(p, q)
            if best is None or d < best[1]:
                best = (q, d)
        return best


def _near_points(ways_a: list[osmload.Way], ways_b: list[osmload.Way]) -> list[LonLat]:
    """Chỗ hai đường đi sát nhau dưới NEAR_M: trung điểm từ đỉnh của đường này tới đoạn gần nhất của đường kia."""
    out: list[LonLat] = []
    for src, dst in ((ways_a, ways_b), (ways_b, ways_a)):
        grid = _SegmentGrid(_segments(dst))
        for w in src:
            for p in w.coords:
                hit = grid.nearest(p)
                if hit and hit[1] <= NEAR_M:
                    q = hit[0]
                    out.append(((p[0] + q[0]) / 2, (p[1] + q[1]) / 2))
    return out


def _nearest_on_ways(ways: list[osmload.Way], p: LonLat) -> tuple[LonLat, float] | None:
    best: tuple[LonLat, float] | None = None
    for a, b in _segments(ways):
        q = _project(p, a, b)
        d = haversine_m(p, q)
        if best is None or d < best[1]:
            best = (q, d)
    return best


_LANDMARK_SPLIT = re.compile(r"\s*(?:\s[-–]\s|[-–]\s|\s[-–]|[();,])\s*")


def landmark_fragments(location: str, note: str, street_a: str) -> list[str]:
    """Các cụm chữ có thể là tên mốc: phần của vị trí không phải street_a, và các ý "mốc: …" trong ghi chú."""
    texts = [location]
    for part in note.split(";"):
        part = part.strip()
        if part.startswith("mốc:"):
            texts.append(part[len("mốc:"):])
    skip = normalize_name(street_a) if street_a else ""
    frags: list[str] = []
    for t in texts:
        for f in _LANDMARK_SPLIT.split(t):
            n = normalize_name(f)
            if len(n) >= 5 and n != skip and n not in frags:
                frags.append(n)
    return frags


def _has_words(text: str, part: str) -> bool:
    """part xuất hiện trong text như cả cụm từ ("ngõ 10" không khớp "ngõ 106")."""
    return re.search(r"(?<!\w)" + re.escape(part) + r"(?!\w)", text) is not None


def locate_landmark(index: StreetIndex, street_a: str, frags: list[str]) -> Located | None:
    """Tìm mốc theo tên điểm OSM; nếu có street_a thì lấy điểm trên đường gần mốc nhất."""
    hits: list[tuple[str, osmload.Point]] = []
    for name, poi in index.pois:
        for f in frags:
            if name == f or (len(f) >= 6 and _has_words(name, f)) or (
                    len(name) >= max(8, 0.6 * len(f)) and _has_words(f, name)):
                hits.append((name, poi))
                break
    if not hits:
        return None
    road = index.ways(street_a) if street_a else []
    spots: list[tuple[LonLat, str]] = []
    for name, poi in hits:
        if road:
            hit = _nearest_on_ways(road, poi.lonlat)
            if hit is None or hit[1] > LANDMARK_MAX_M:
                continue
            spots.append((hit[0], poi.tags["name"]))
        else:
            spots.append((poi.lonlat, poi.tags["name"]))
    if not spots:
        return None
    clusters = _clusters([p for p, _ in spots])
    names = sorted({n for _, n in spots})[:3]
    if len(clusters) > 1:
        return Located("point", None, "ambiguous", len(clusters),
                       f"mốc OSM khớp {len(clusters)} chỗ: " + ", ".join(names), [centroid(c) for c in clusters])
    return Located("point", centroid(clusters[0]), "landmark", len(spots), "mốc OSM: " + ", ".join(names))


def resolve_by_neighbors(rows: list[tuple[int | None, Located]]) -> None:
    """Chọn một trong các vị trí của điểm ambiguous theo các điểm có STT gần nó đã định vị.

    Danh sách công bố xếp theo khu vực, nên các STT liền nhau thường ở gần nhau.
    """
    known = [(sid, loc.lonlat) for sid, loc in rows if sid is not None and loc.lonlat and loc.match in LOCATED]
    for sid, loc in rows:
        if loc.match != "ambiguous" or not loc.options or sid is None or not known:
            continue
        near = sorted(known, key=lambda k: abs(k[0] - sid))[:NEIGHBORS]
        lons = sorted(p[0] for _, p in near)
        lats = sorted(p[1] for _, p in near)
        ref = (lons[len(lons) // 2], lats[len(lats) // 2])
        ranked = sorted(loc.options, key=lambda o: haversine_m(o, ref))
        best = haversine_m(ranked[0], ref)
        second = haversine_m(ranked[1], ref) if len(ranked) > 1 else float("inf")
        if best <= NEIGHBOR_MAX_M and second >= 1.5 * best:
            loc.lonlat = ranked[0]
            loc.match = "by_neighbors"
            loc.note += f"; chọn chỗ gần các điểm STT lân cận ({best:.0f} m)"


def locate_row(index: StreetIndex, row: dict[str, str]) -> Located:
    street_a = row.get("street_a") or ""
    if row.get("lat") and row.get("lon"):
        return Located("point", (float(row["lon"]), float(row["lat"])), "fixed", 1, "toạ độ đọc tay trên bản đồ OSM")
    loc = locate(index, street_a, row.get("street_b") or "", row.get("kind") or "")
    if loc.match in {"manual", "street_not_found", "not_found"} and loc.site_kind == "point":
        frags = landmark_fragments(row.get("location") or "", row.get("transcription_note") or "", street_a)
        if frags:
            # Với mốc, street_a chỉ dùng khi tìm thấy đường đó.
            lm = locate_landmark(index, street_a if index.ways(street_a) else "", frags)
            if lm is not None:
                return lm
    return loc


def locate_file(in_csv: Path, osm_file: Path, out_csv: Path) -> Counter[str]:
    data = osmload.load(osm_file)
    index = StreetIndex(data.ways, data.pois)
    counts: Counter[str] = Counter()
    with in_csv.open(encoding="utf-8", newline="") as fin, out_csv.open("w", encoding="utf-8", newline="") as fout:
        reader = csv.DictReader(fin)
        missing = [c for c in INPUT_COLUMNS if c not in (reader.fieldnames or [])]
        if missing:
            raise SystemExit(f"{in_csv}: thiếu cột {missing}")
        writer = csv.DictWriter(fout, fieldnames=OUTPUT_COLUMNS, extrasaction="ignore")
        writer.writeheader()
        rows = list(reader)
        located = [locate_row(index, row) for row in rows]
        resolve_by_neighbors([(_site_number(r), loc) for r, loc in zip(rows, located)])
        for row, loc in zip(rows, located):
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


def _site_number(row: dict[str, str]) -> int | None:
    m = re.match(r"\d+", row.get("site_id") or "")
    return int(m.group()) if m else None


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
