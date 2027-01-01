"""Giới hạn tốc độ suy từ biển, cho những con đường bản đồ chưa có số (hoặc ghi sai, đã soát).

Một biển đứng lẻ chỉ khớp số bản đồ khoảng 4/10: biển hay thuộc một làn, nhánh ra, đường bên cạnh, hoặc chỉ dành cho xe tải.
Nên chỉ điền quãng nằm giữa hai biển cùng số, cùng chiều, không có biển khác số ở giữa, trên đường không phải cao tốc, và
cả hai biển đã được xem ảnh. Kết quả xem ảnh ở repo riêng tư maps-collector:

    soat/toc-do.csv      lat,lon,kmh,ket_qua,ly_do   ket_qua: "dùng" hoặc "bỏ"
    soat/toc-do-de.csv   duong,kmh,ban_do_ghi        đường được phép ghi đè số của bản đồ
"""

from __future__ import annotations

import csv
import math
import sqlite3
import struct
from collections import defaultdict
from dataclasses import dataclass, field
from pathlib import Path

from .roadsdb import CLASSES

SERVICE = CLASSES.index("service")
ALLEY, ONEWAY = 64, 1
SNAP_M = 20.0
BESIDE_M = 35.0
MAX_ANGLE = 35.0
MAX_GAP_M = 3000.0
MIN_SHARE = 0.6  # phần của đường phải nằm trong quãng giữa hai biển
MIN_KMH = 20
CELL = 2000

Node = tuple[int, int]
Side = tuple[int, int]  # (đường, +1 theo chiều vẽ hoặc -1)


@dataclass
class Way:
    name: str
    flags: int
    layer: int
    cls: int
    limits: tuple[int, ...]  # như trong tệp: ô tô xuôi, ngược; xe máy xuôi, ngược; độ tin cậy ô tô, xe máy
    points: list[Node]
    length: float = 0.0

    def limit(self, direction: int) -> int:
        """Số của bản đồ cho ô tô; 0 nếu chưa có hoặc chỉ là mức mặc định theo luật."""
        return self.limits[0 if direction > 0 else 1] if self.limits[4] == 2 else 0


@dataclass
class Sign:
    lat: float
    lon: float
    kmh: int
    travel: float
    reviewed: bool = False

    @property
    def node(self) -> Node:
        return round(self.lat * 1e6), round(self.lon * 1e6)


@dataclass
class Fill:
    kmh: int
    signs: list[Sign] = field(default_factory=list)
    metres: float = 0.0


def read_ways(raw: bytes) -> list[Way]:
    at = 6

    def take(fmt: str) -> tuple:
        nonlocal at
        v = struct.unpack_from(">" + fmt, raw, at)
        at += struct.calcsize(">" + fmt)
        return v

    def text() -> str:
        nonlocal at
        n, = take("H")
        at += n
        return raw[at - n:at].decode("utf-8")

    if raw[:6] != b"GNRD\x00\x02":
        raise SystemExit("roads.bin không đúng phiên bản")
    text()
    names = [text() for _ in range(take("i")[0])]
    ways = []
    for _ in range(take("i")[0]):
        name, flags, layer, cls, *limits = take("iBbB6B")
        count, lat, lon = take("Hii")
        points = [(lat, lon)]
        steps = take(f"{2 * (count - 1)}h")
        for a, b in zip(steps[::2], steps[1::2]):
            lat, lon = lat + a, lon + b
            points.append((lat, lon))
        ways.append(Way(names[name], flags, layer, cls, tuple(limits), points, sum(map(metres, points, points[1:]))))
    return ways


def _xy(a: Node, b: Node) -> tuple[float, float]:
    return (b[1] - a[1]) * 0.11132 * math.cos(math.radians(a[0] / 1e6)), (b[0] - a[0]) * 0.11132


def metres(a: Node, b: Node) -> float:
    return math.hypot(*_xy(a, b))


def _bearing(a: Node, b: Node) -> float:
    x, y = _xy(a, b)
    return math.degrees(math.atan2(x, y)) % 360


def _turn(a: float, b: float) -> float:
    return abs((a - b + 180) % 360 - 180)


def _cells(a: Node, b: Node):
    for r in range(min(a[0], b[0]) // CELL, max(a[0], b[0]) // CELL + 1):
        for c in range(min(a[1], b[1]) // CELL, max(a[1], b[1]) // CELL + 1):
            yield r, c


class Network:
    def __init__(self, ways: list[Way]) -> None:
        self.ways = ways
        self.at: dict[Node, list[tuple[int, int]]] = defaultdict(list)
        self.grid: dict[Node, set[int]] = defaultdict(set)
        for w, way in enumerate(ways):
            if way.flags & ALLEY or way.cls >= SERVICE:
                continue
            for i, p in enumerate(way.points):
                self.at[p].append((w, i))
            for a, b in zip(way.points, way.points[1:]):
                for c in _cells(a, b):
                    self.grid[c].add(w)

    def near(self, p: Node, travel: float, max_m: float) -> list[tuple[float, int, int, float]]:
        """Các đường cùng chiều, gần trước: (cách, đường, chiều, mét từ đầu đường theo chiều đi)."""
        r, c = p[0] // CELL, p[1] // CELL
        out = []
        for w in {w for i in (-1, 0, 1) for j in (-1, 0, 1) for w in self.grid.get((r + i, c + j), ())}:
            way, best, passed = self.ways[w], None, 0.0
            for a, b in zip(way.points, way.points[1:]):
                (ax, ay), (bx, by) = _xy(p, a), _xy(p, b)
                dx, dy = bx - ax, by - ay
                size = math.hypot(dx, dy)
                if size:
                    t = max(0.0, min(1.0, -(ax * dx + ay * dy) / size**2))
                    d = math.hypot(ax + t * dx, ay + t * dy)
                    off = _turn(math.degrees(math.atan2(dx, dy)), travel)
                    way_dir = 1 if off < 90 else -1
                    if d <= max_m and min(off, 180 - off) <= MAX_ANGLE and not (way_dir < 0 and way.flags & ONEWAY) and (best is None or d < best[0]):
                        best = d, way_dir, passed + t * size
                    passed += size
            if best:
                out.append((best[0], w, best[1], best[2] if best[1] > 0 else way.length - best[2]))
        return sorted(out)

    def onward(self, side: Side) -> tuple[int, int, float] | None:
        """Đường đi tiếp từ cuối đường này, và đã ở mét thứ mấy của nó (nối vào giữa đường thì khác 0): ưu tiên cùng tên, rồi cùng cấp, rồi thẳng nhất."""
        w, d = side
        way = self.ways[w]
        points = way.points if d > 0 else way.points[::-1]
        end, heading = points[-1], _bearing(points[-2], points[-1])
        found = []
        for v, i in self.at[end]:
            other = self.ways[v]
            for e in (1, -1):
                if v == w or (e < 0 and other.flags & ONEWAY) or not 0 <= i + e < len(other.points):
                    continue
                turn = _turn(_bearing(end, other.points[i + e]), heading)
                if turn <= 60:
                    found.append((not other.name or other.name != way.name, abs(other.cls - way.cls), turn, v, e, i))
        if not found:
            return None
        *_, v, e, i = min(found)
        behind = self.ways[v].points[:i + 1] if e > 0 else self.ways[v].points[i:]
        return v, e, sum(map(metres, behind, behind[1:]))

    def place(self, signs: list[Sign]) -> dict[Side, list[tuple[float, Sign]]]:
        """Gắn biển vào đường; bỏ biển ở cao tốc, nhánh nối, và chỗ có đường khác chạy song song."""
        on: dict[Side, list[tuple[float, Sign]]] = defaultdict(list)
        for s in signs:
            # Đường nhỏ phải gần hơn hẳn mới thắng đường lớn.
            hits = sorted((d + (3 if self.ways[w].cls >= 10 else 0), w, k, m) for d, w, k, m in self.near(s.node, s.travel, SNAP_M))
            if not hits:
                continue
            _, w, k, m = hits[0]
            way = self.ways[w]
            if way.cls < 2 or (way.cls < 10 and way.cls % 2) or "cao tốc" in way.name:
                continue
            if any(self._beside(way, self.ways[v]) for _, v, _, _ in self.near(s.node, s.travel, BESIDE_M) if v != w):
                continue
            on[w, k].append((m, s))
        for found in on.values():
            found.sort(key=lambda x: x[0])
        return on

    @staticmethod
    def _beside(way: Way, other: Way) -> bool:
        if {way.points[0], way.points[-1]} & {other.points[0], other.points[-1]}:
            return False  # đoạn trước hoặc sau của chính con đường
        return other.layer != way.layer or (other.cls != way.cls and other.cls < 10)

    def between(self, signs: list[Sign]) -> dict[Side, Fill]:
        """Các đường nằm phần lớn giữa hai biển liền nhau cùng số."""
        on = self.place(signs)
        found: dict[Side, dict[int, Fill]] = defaultdict(dict)

        def add(side: Side, m: float, a: Sign, b: Sign) -> None:
            f = found[side].setdefault(a.kmh, Fill(a.kmh))
            f.metres += m
            f.signs += [s for s in (a, b) if s not in f.signs]

        for side, here in on.items():
            for (m, a), (n, b) in zip(here, here[1:]):
                if a.kmh == b.kmh and n - m <= MAX_GAP_M:
                    add(side, n - m, a, b)
            m, a = here[-1]
            rest = self.ways[side[0]].length - m
            parts, gone, now, seen = [(side, rest)], rest, side, {side[0]}
            while gone < MAX_GAP_M:
                step = self.onward(now)
                if step is None or step[0] in seen:
                    break
                now, start = step[:2], step[2]
                seen.add(now[0])
                later = [(n - start, b) for n, b in on.get(now, ()) if n >= start]
                if later:
                    n, b = later[0]
                    if a.kmh == b.kmh and gone + n <= MAX_GAP_M:
                        for s, x in [*parts, (now, n)]:
                            add(s, x, a, b)
                    break
                size = self.ways[now[0]].length - start
                parts.append((now, size))
                gone += size
        out = {}
        for side, by_speed in found.items():
            best = max(by_speed.values(), key=lambda f: f.metres)
            if len(by_speed) == 1 and best.metres >= MIN_SHARE * self.ways[side[0]].length:
                out[side] = best
        return out


def read_signs(db: sqlite3.Connection, reviewed: Path) -> list[Sign]:
    with reviewed.open(encoding="utf-8", newline="") as f:
        verdict = {(round(float(r["lat"]), 6), round(float(r["lon"]), 6), int(r["kmh"])): r["ket_qua"] for r in csv.DictReader(f)}
    out = []
    for lat, lon, kmh, travel in db.execute(
            "SELECT lat, lon, speed_kmh, travel_deg FROM point_full WHERE kind = 'speed_limit' AND confidence_level >= 2 "
            "AND travel_deg IS NOT NULL AND speed_kmh >= ? AND plate IS NULL ORDER BY lat, lon, travel_deg, speed_kmh", [MIN_KMH]):
        v = verdict.get((round(lat, 6), round(lon, 6), kmh))
        if v != "bỏ":
            out.append(Sign(lat, lon, kmh, travel, v == "dùng"))
    return out


def fills(net: Network, signs: list[Sign], override: set[tuple[str, int, int]]) -> tuple[dict[Side, Fill], list[Sign]]:
    """(giới hạn được điền, các biển còn phải xem ảnh hoặc trái với số bản đồ mà chưa ai quyết)."""
    use, todo = {}, []
    for (w, d), f in net.between(signs).items():
        old = net.ways[w].limit(d)
        if old == f.kmh:
            continue
        # Bản đồ ghi số khác: chờ người xem quyết, không lặng lẽ bỏ qua. Biển đúng thì thêm đường vào override, biển sai thì "bỏ".
        disputed = bool(old) and (net.ways[w].name, f.kmh, old) not in override
        unseen = [s for s in f.signs if disputed or not s.reviewed]
        if unseen:
            todo += [s for s in unseen if s not in todo]
        else:
            use[w, d] = f
    return use, todo


def read_override(path: Path) -> set[tuple[str, int, int]]:
    with path.open(encoding="utf-8", newline="") as f:
        return {(r["duong"], int(r["kmh"]), int(r["ban_do_ghi"])) for r in csv.DictReader(f)}


def rows(net: Network, use: dict[Side, Fill]) -> list[tuple[int, ...]]:
    """Mỗi đường một dòng cho gói: điểm đầu, điểm cuối, số điểm (để app nhận ra đường), km/h xuôi, ngược (0: không đổi)."""
    out = []
    for w in sorted({w for w, _ in use}):
        p = net.ways[w].points
        speed = [use[w, d].kmh if (w, d) in use else 0 for d in (1, -1)]
        out.append((*p[0], *p[-1], len(p), *speed))
    return out
