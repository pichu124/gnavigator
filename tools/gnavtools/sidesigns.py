"""Biển dừng lại, nhường đường đứng ở đầu ngõ là của xe từ ngõ ra, không phải của đường lớn.

Chiều của biển suy từ ảnh. Xe chụp chạy trên đường lớn nhìn thấy biển đầu ngõ hơi xoay về phía mình nên chiều hay bị ghi
theo đường lớn, và người đi đường lớn bị báo nhầm.
"""

from __future__ import annotations

from collections import defaultdict

from .tocdo import ONEWAY, Node, Way, _bearing, _turn, metres

NEAR_M = 35.0
ALIGNED = 45.0
CELL = 400  # khoảng 40 m


class Junctions:
    """Các nút có đường nhỏ nối vào đường lớn hơn."""

    def __init__(self, ways: list[Way]) -> None:
        at: dict[Node, list[tuple[int, int]]] = defaultdict(list)
        for w, way in enumerate(ways):
            for i, p in enumerate(way.points):
                at[p].append((w, i))
        self.grid: dict[Node, list[tuple[Node, list[float], list[float]]]] = defaultdict(list)
        for p, here in at.items():
            ranks = {w: self._rank(ways[w]) for w, _ in here}
            if len(ranks) < 2:
                continue
            top, side, main = min(ranks.values()), [], []
            for w, i in here:
                points = ways[w].points
                for j in (i - 1, i + 1):
                    if 0 <= j < len(points) and not (j > i and ways[w].flags & ONEWAY):
                        (main if ranks[w] == top else side).append(_bearing(points[j], p))
            self.grid[p[0] // CELL, p[1] // CELL].append((p, side, main))

    @staticmethod
    def _rank(way: Way) -> int:
        """Đường nối (_link) ngang hàng với đường chính của nó."""
        return way.cls // 2 if way.cls < 10 else way.cls - 5

    def side_road(self, at: Node, travel: float) -> float | None:
        """Chiều đi ra của đường nhánh mà biển này thuộc về; None: biển của đường lớn hoặc không rõ."""
        r, c = at[0] // CELL, at[1] // CELL
        near = [(metres(at, p), side, main) for a in (-1, 0, 1) for b in (-1, 0, 1) for p, side, main in self.grid.get((r + a, c + b), ())]
        near = [n for n in near if n[0] <= NEAR_M]
        side = [(m, h) for m, hs, _ in near for h in hs]
        if not side:
            return None
        main = min((_turn(h, travel) for _, _, hs in near for h in hs), default=180.0)
        m, h = min(side, key=lambda x: _turn(x[1], travel))
        if _turn(h, travel) <= min(ALIGNED, main):
            return travel
        return min(side)[1]
