"""Dựng gói biển báo và camera để nạp riêng vào app điện thoại, từ kho riêng tư pichu124/maps-collector.

    python -m gnavtools.goi <maps-collector>/app/maps.sqlite --out <chỗ ngoài repo này>/bien-bao.gnav

Phần lớn điểm đọc từ ảnh Mapillary. Điều khoản của họ cấm dùng với dẫn đường thời gian thực; chủ dự án đã biết và
quyết định dùng trên máy mình (31/12/2026). Repo và APK đều công khai nên gói không nằm trong đó: lệnh từ chối ghi vào repo này.

Định dạng (số nguyên big-endian; đọc bằng android/app/.../safety/SignPack.kt):
    "GNSG", u16 phiên bản, chuỗi ghi chú nguồn (u16 độ dài byte + UTF-8)
    u32 số biển, mỗi biển: i32 lat, i32 lon (độ x 1e6), u8 loại (KINDS), u8 km/h (0: không có số),
        u16 chiều xe đi mà biển nhắm tới (độ, 0 = bắc), u8 cờ (1: có biển phụ kèm điều kiện)
    u32 số camera, mỗi camera: i32 lat, i32 lon
"""

from __future__ import annotations

import argparse
import sqlite3
import struct
from pathlib import Path

REPO = Path(__file__).resolve().parents[2]
MAGIC = b"GNSG"
VERSION = 1
SCHEMA = "2"  # schema_version của maps.sqlite
MIN_LEVEL = 2
MIN_KMH = 20  # biển 5, 10, 15 phần lớn ở cổng cơ quan, bãi xe, không phải của đường đang chạy
PLATE = 1

# Mã loại, trùng với SignKind trong SignPack.kt; chỉ thêm vào cuối. Không lấy biển có ở khắp nơi (chỗ sang đường, giao nhau),
# biển chỉ dành cho xe tải, và biển chiều cao, tải trọng vì kho không có số.
KINDS = {k: i + 1 for i, k in enumerate([
    "speed_limit", "dangerous_bend", "speed_bump", "road_narrows", "children", "railway_crossing", "roadworks",
    "stop", "slow_down", "falling_rocks", "steep_hill", "slippery_road", "no_overtaking", "other_danger",
    "no_left_turn", "no_right_turn", "no_u_turn", "no_left_or_u_turn", "no_right_or_u_turn", "no_left_or_right_turn", "no_straight",
    "no_left_turn_car", "no_right_turn_car", "no_u_turn_car", "no_left_or_u_turn_car",
    "urban_area_start", "urban_area_end", "end_speed_limit", "end_all_restrictions", "end_no_overtaking",
    "camera_sign", "traffic_light_ahead", "roundabout_ahead", "give_way", "give_way_oncoming",
    "tunnel", "cliff_or_quay", "two_way_traffic", "two_way_or_winding", "dual_carriageway",
    "animals", "cyclists", "only_left", "only_right", "only_straight",
    "only_left_or_right", "only_straight_or_left", "only_straight_or_right", "no_straight_or_turn", "motor_road",
    "no_motorcycle", "no_car_motorcycle", "dead_end",
])}

Sign = tuple[int, int, int, int, int, int]


def signs(db: sqlite3.Connection) -> list[Sign]:
    marks = ",".join("?" * len(KINDS))
    rows = db.execute(
        f"SELECT lat, lon, kind, speed_kmh, travel_deg, plate FROM point_full WHERE kind IN ({marks}) "
        "AND confidence_level >= ? AND travel_deg IS NOT NULL ORDER BY lat, lon, kind, travel_deg", [*KINDS, MIN_LEVEL])
    return [(round(lat * 1e6), round(lon * 1e6), KINDS[kind], kmh or 0 if kind == "speed_limit" else 0, deg % 360, PLATE if plate else 0)
            for lat, lon, kind, kmh, deg, plate in rows if kind != "speed_limit" or (kmh or 0) >= MIN_KMH]


def cameras(db: sqlite3.Connection) -> list[tuple[int, int]]:
    """Chỉ camera thấy trong ảnh mà chưa có trong danh sách công bố; phần đã công bố thì app có sẵn trong roads.bin."""
    return [(round(lat * 1e6), round(lon * 1e6)) for lat, lon in db.execute(
        "SELECT c.lat, c.lon FROM camera c JOIN confidence f ON f.id = c.confidence_id "
        "WHERE c.status = 'not_listed' AND f.level >= ? ORDER BY c.lat, c.lon", [MIN_LEVEL])]


def pack(note: str, found: list[Sign], cams: list[tuple[int, int]]) -> bytes:
    raw = note.encode("utf-8")
    return b"".join([
        MAGIC, struct.pack(">HH", VERSION, len(raw)), raw,
        struct.pack(">I", len(found)), *(struct.pack(">iiBBHB", *s) for s in found),
        struct.pack(">I", len(cams)), *(struct.pack(">ii", *c) for c in cams),
    ])


def main(argv: list[str] | None = None) -> None:
    p = argparse.ArgumentParser(description="Dựng gói biển báo nạp riêng vào app")
    p.add_argument("kho", type=Path)
    p.add_argument("--out", type=Path, required=True)
    a = p.parse_args(argv)
    if a.out.resolve().is_relative_to(REPO):
        raise SystemExit("Repo này công khai: hãy ghi gói ra ngoài.")
    db = sqlite3.connect(f"{a.kho.resolve().as_uri()}?mode=ro", uri=True)
    meta = dict(db.execute("SELECT key, value FROM meta"))
    if meta.get("schema_version") != SCHEMA:
        raise SystemExit(f"Kho có cấu trúc bản {meta.get('schema_version')}, công cụ này đọc bản {SCHEMA}.")
    found, cams = signs(db), cameras(db)
    note = (f"Biển báo và camera, bản {meta['data_version']}, © Mapillary (CC BY-SA 4.0), "
            "những người đóng góp OpenStreetMap (ODbL). Dùng riêng, không phát hành.")
    a.out.write_bytes(pack(note, found, cams))
    print(f"{len(found)} biển, {len(cams)} camera, {a.out.stat().st_size / 1024:.0f} KB")


if __name__ == "__main__":
    main()
