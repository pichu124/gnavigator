"""Giới hạn tốc độ mặc định theo loại xe và loại đường.

Nguồn: Thông tư 38/2024/TT-BGTVT, đã đối chiếu nguyên văn ngày 2026-12-21
(bản trích: data/legal/tt38-2024-dieu6-8.md).

- Điều 6, Bảng 1 (trong khu vực đông dân cư): mọi xe cơ giới trừ Điều 7, 8: 60 / 50.
- Điều 6, Bảng 2 (ngoài khu vực đông dân cư): ô tô chở người đến 28 chỗ: 90 / 80;
  xe mô tô: 70 / 60.
- Điều 7: xe gắn máy: 40, không phân biệt loại đường.
Cặp số theo thứ tự: đường đôi hoặc một chiều từ hai làn xe cơ giới / đường hai chiều
hoặc một chiều một làn xe cơ giới. Không áp dụng cho đường cao tốc.
"""

from __future__ import annotations

import re
from dataclasses import dataclass
from enum import Enum

VERIFIED_AGAINST_TEXT = True
SOURCE = "Thông tư 38/2024/TT-BGTVT"


class Vehicle(str, Enum):
    CAR = "car"                # ô tô con
    MOTORCYCLE = "motorcycle"  # xe mô tô
    MOPED = "moped"            # xe gắn máy


class RoadKind(str, Enum):
    # đường đôi; đường một chiều có từ hai làn xe cơ giới trở lên
    DUAL = "dual"
    # đường hai chiều; đường một chiều có một làn xe cơ giới
    SINGLE = "single"


# (vehicle, urban, road_kind) -> km/h
_TABLE: dict[tuple[Vehicle, bool, RoadKind], int] = {
    (Vehicle.CAR, True, RoadKind.DUAL): 60,
    (Vehicle.CAR, True, RoadKind.SINGLE): 50,
    (Vehicle.MOTORCYCLE, True, RoadKind.DUAL): 60,
    (Vehicle.MOTORCYCLE, True, RoadKind.SINGLE): 50,
    (Vehicle.CAR, False, RoadKind.DUAL): 90,
    (Vehicle.CAR, False, RoadKind.SINGLE): 80,
    (Vehicle.MOTORCYCLE, False, RoadKind.DUAL): 70,
    (Vehicle.MOTORCYCLE, False, RoadKind.SINGLE): 60,
}
MOPED_LIMIT = 40

ONEWAY_VALUES = {"yes", "1", "-1", "true"}


@dataclass(frozen=True)
class RoadClass:
    kind: RoadKind
    # "tag": suy từ thẻ lanes / dual_carriageway; "guess": suy từ cấp đường
    basis: str


def default_limit(vehicle: Vehicle, urban: bool, kind: RoadKind) -> int:
    if vehicle is Vehicle.MOPED:
        return MOPED_LIMIT
    return _TABLE[(vehicle, urban, kind)]


def _int_or_none(text: str | None) -> int | None:
    if text is None:
        return None
    m = re.match(r"^\s*(\d+)", text)
    return int(m.group(1)) if m else None


def classify_road(tags: dict[str, str]) -> RoadClass | None:
    """Xếp đoạn đường vào DUAL/SINGLE theo thẻ OSM. None với đường cao tốc (theo biển riêng).

    Đây là quy tắc theo thẻ cho bài thử 7. Nhận biết đường đôi theo hình học (hai nhánh một
    chiều song song cùng tên) để cho Giai đoạn 2.
    """
    hw = tags.get("highway", "")
    if hw.startswith("motorway"):
        return None
    if tags.get("dual_carriageway") == "yes":
        return RoadClass(RoadKind.DUAL, "tag")
    oneway = tags.get("oneway", "no") in ONEWAY_VALUES or tags.get("junction") == "roundabout"
    lanes = _int_or_none(tags.get("lanes"))
    if not oneway:
        return RoadClass(RoadKind.SINGLE, "tag")
    if lanes is not None:
        return RoadClass(RoadKind.DUAL if lanes >= 2 else RoadKind.SINGLE, "tag")
    if hw.split("_")[0] in {"trunk", "primary", "secondary"}:
        return RoadClass(RoadKind.DUAL, "guess")
    return RoadClass(RoadKind.SINGLE, "guess")


@dataclass(frozen=True)
class MaxSpeed:
    kmh: int | None
    explicit: bool  # True khi là con số; False với giá trị ngầm định như "VN:urban"
    raw: str


def parse_maxspeed(raw: str | None) -> MaxSpeed | None:
    if raw is None or raw.strip() == "":
        return None
    text = raw.strip()
    m = re.fullmatch(r"(\d+)\s*(mph|km/h|kmh|kph)?", text)
    if m:
        value = int(m.group(1))
        if m.group(2) == "mph":
            value = round(value * 1.609344)
        return MaxSpeed(value, True, raw)
    return MaxSpeed(None, False, raw)


def way_maxspeed(tags: dict[str, str]) -> MaxSpeed | None:
    """maxspeed của đoạn; nếu chỉ có theo chiều thì lấy maxspeed:forward."""
    for key in ("maxspeed", "maxspeed:forward", "maxspeed:backward"):
        ms = parse_maxspeed(tags.get(key))
        if ms is not None:
            return ms
    return None
