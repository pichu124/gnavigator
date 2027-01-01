"""Dựng gói biển báo và camera để nạp riêng vào app điện thoại, từ kho riêng tư pichu124/maps-collector.

    python -m gnavtools.goi <maps-collector>/app/maps.sqlite --out <chỗ ngoài repo này>/bien-bao.gnav

Phần lớn điểm đọc từ ảnh Mapillary. Điều khoản của họ cấm dùng với dẫn đường thời gian thực; chủ dự án đã biết và
quyết định dùng trên máy mình (31/12/2026). Repo và APK đều công khai nên gói không nằm trong đó: lệnh từ chối ghi vào repo này.

Định dạng (số nguyên big-endian; đọc bằng android/app/.../safety/SignPack.kt):
    "GNSG", u16 phiên bản, chuỗi ghi chú nguồn (u16 độ dài byte + UTF-8)
    u32 số biển, mỗi biển: i32 lat, i32 lon (độ x 1e6), u8 loại (KINDS), u8 km/h (0: không có số),
        u16 chiều xe đi mà biển nhắm tới (độ, 0 = bắc), u8 cờ (1: có biển phụ kèm điều kiện; 2: app không vẽ, vì là biển của đường nhánh hoặc chỗ đó đã vẽ một biển y hệt)
    u32 số camera, mỗi camera: i32 lat, i32 lon
    u32 số đường có giới hạn suy từ biển (tocdo.py), mỗi đường: i32 lat, lon điểm đầu, i32 lat, lon điểm cuối, u16 số điểm
        (để app nhận ra đường trong roads.bin), u8 km/h theo chiều vẽ, u8 km/h chiều ngược (0: không đổi). App trước 0.8.5 bỏ qua phần này.

Có thư mục soat/ trong kho thì gói kèm giới hạn tốc độ; phải đưa --duong là roads.bin của đúng bản app sẽ dùng.
"""

from __future__ import annotations

import argparse
import csv
import math
import sqlite3
import struct
from pathlib import Path

from . import sidesigns, tocdo

REPO = Path(__file__).resolve().parents[2]
MAGIC = b"GNSG"
VERSION = 1
SCHEMA = "2"  # schema_version của maps.sqlite
MIN_LEVEL = 2
MIN_KMH = 20  # biển 5, 10, 15 phần lớn ở cổng cơ quan, bãi xe, không phải của đường đang chạy
PLATE, HIDE = 1, 2
# Cùng một cột chụp từ hai chuyến xe thường lệch 10-20 m, có khi tới 40 m. Hai cột thật giống hệt nhau, cùng chiều, trong tầm đó
# gộp cũng không mất cảnh báo: app vốn chỉ báo một lần cho các biển giống nhau trong 80 m (SAME_SIGN_M).
SAME_M = 40.0
SAME_TURN = 60
SAME_SPOT_M = 25.0  # khác chiều thì giữ cả hai để báo cho xe từng chiều, nhưng chỉ vẽ một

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
    "accident_area", "rollover_risk", "two_way_crossing",
])}

Sign = tuple[int, int, int, int, int, int]
Gone = dict[str, list[tuple[float, float, str]]]
GONE_M = 15.0


def read_gone(path: Path) -> Gone:
    """Biển, camera đã xem ảnh thấy bị tháo (soat/da-go.csv, do tim_go.py của skill cap-nhat-bien-camera ghi): tên loại -> [(lat, lon, ngày ảnh cuối không còn thấy)]."""
    out: Gone = {}
    if path.exists():
        with path.open(encoding="utf-8", newline="") as f:
            for r in csv.DictReader(f):
                kind = "camera" if r["loai"].startswith("camera ") else r["loai"]
                out.setdefault(kind, []).append((float(r["lat"]), float(r["lon"]), r["den_ngay"]))
    return out


def is_gone(gone: Gone, kind: str, lat: float, lon: float, seen: str | None) -> bool:
    """Thấy lại sau ngày đó thì coi như có biển mới."""
    return any((seen or "") <= day and math.hypot((lat - a) * 111_320, (lon - o) * 111_320 * math.cos(math.radians(lat))) <= GONE_M
               for a, o, day in gone.get(kind, ()))


def signs(db: sqlite3.Connection, gone: Gone = {}, net: sidesigns.Junctions | None = None, merge: bool = True) -> list[Sign]:
    marks = ",".join("?" * len(KINDS))
    rows = db.execute(
        f"SELECT lat, lon, kind, speed_kmh, travel_deg, plate, name_vi, observed_on FROM point_full WHERE kind IN ({marks}) "
        "AND confidence_level >= ? AND travel_deg IS NOT NULL ORDER BY observed_on DESC, lat, lon, kind, travel_deg", [*KINDS, MIN_LEVEL])
    out = []
    for lat, lon, kind, kmh, deg, plate, name, seen in rows:
        if (kind == "speed_limit" and (kmh or 0) < MIN_KMH) or is_gone(gone, name, lat, lon, seen):
            continue
        at, flags = (round(lat * 1e6), round(lon * 1e6)), PLATE if plate else 0
        if net and kind in ("stop", "give_way") and (own := net.side_road(at, deg)) is not None:
            deg, flags = round(own), flags | HIDE
        out.append((*at, KINDS[kind], kmh or 0 if kind == "speed_limit" else 0, deg % 360, flags))
    return sorted(one_mark(merged(out)) if merge else out)


def merged(found: list[Sign]) -> list[Sign]:
    """Gộp các điểm cùng loại, cùng số, gần cùng chiều, sát nhau thành một, giữ điểm đứng trước trong danh sách."""
    kept: list[Sign] = []
    near: dict[tuple[int, int], list[int]] = {}
    for s in found:
        r, c = s[0] // 500, s[1] // 500  # ô khoảng 50 m
        twin = next((i for a in (-1, 0, 1) for b in (-1, 0, 1) for i in near.get((r + a, c + b), ())
                     if kept[i][2:4] == s[2:4] and tocdo._turn(kept[i][4], s[4]) <= SAME_TURN and tocdo.metres(kept[i][:2], s[:2]) <= SAME_M), None)
        if twin is None:
            near.setdefault((r, c), []).append(len(kept))
            kept.append(s)
        else:
            kept[twin] = (*kept[twin][:5], kept[twin][5] | s[5])
    return kept


def one_mark(found: list[Sign]) -> list[Sign]:
    """Chỗ có nhiều biển cùng loại, cùng số (ghi khác chiều nhau) thì chỉ một biển được vẽ."""
    out: list[Sign] = []
    drawn: dict[tuple[int, int], list[Sign]] = {}
    for s in found:
        r, c = s[0] // 500, s[1] // 500
        if not s[5] & HIDE:
            if any(o[2:4] == s[2:4] and tocdo.metres(o[:2], s[:2]) <= SAME_SPOT_M
                   for a in (-1, 0, 1) for b in (-1, 0, 1) for o in drawn.get((r + a, c + b), ())):
                s = (*s[:5], s[5] | HIDE)
            else:
                drawn.setdefault((r, c), []).append(s)
        out.append(s)
    return out


def cameras(db: sqlite3.Connection, gone: Gone = {}) -> list[tuple[int, int]]:
    """Chỉ camera thấy trong ảnh mà chưa có trong danh sách công bố; phần đã công bố thì app có sẵn trong roads.bin."""
    return [(round(lat * 1e6), round(lon * 1e6)) for lat, lon, seen in db.execute(
        "SELECT c.lat, c.lon, c.observed_on FROM camera c JOIN confidence f ON f.id = c.confidence_id "
        "WHERE c.status = 'not_listed' AND f.level >= ? ORDER BY c.lat, c.lon", [MIN_LEVEL])
        if not is_gone(gone, "camera", lat, lon, seen)]


def pack(note: str, found: list[Sign], cams: list[tuple[int, int]], limits: list[tuple[int, ...]] = ()) -> bytes:
    raw = note.encode("utf-8")
    return b"".join([
        MAGIC, struct.pack(">HH", VERSION, len(raw)), raw,
        struct.pack(">I", len(found)), *(struct.pack(">iiBBHB", *s) for s in found),
        struct.pack(">I", len(cams)), *(struct.pack(">ii", *c) for c in cams),
        struct.pack(">I", len(limits)), *(struct.pack(">iiiiHBB", *x) for x in limits),
    ])


def main(argv: list[str] | None = None) -> int:
    """Ghi gói; trả về số biển và camera trước khi gộp các điểm trùng."""
    p = argparse.ArgumentParser(description="Dựng gói biển báo nạp riêng vào app")
    p.add_argument("kho", type=Path)
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--duong", type=Path, help="roads.bin; thiếu thì gói không kèm giới hạn tốc độ")
    p.add_argument("--can-soat", type=Path, help="ghi ra CSV các biển tốc độ cần xem ảnh để điền tiếp")
    a = p.parse_args(argv)
    if a.out.resolve().is_relative_to(REPO):
        raise SystemExit("Repo này công khai: hãy ghi gói ra ngoài.")
    db = sqlite3.connect(f"{a.kho.resolve().as_uri()}?mode=ro", uri=True)
    meta = dict(db.execute("SELECT key, value FROM meta"))
    if meta.get("schema_version") != SCHEMA:
        raise SystemExit(f"Kho có cấu trúc bản {meta.get('schema_version')}, công cụ này đọc bản {SCHEMA}.")
    seen = a.kho.resolve().parents[1] / "soat"
    gone = read_gone(seen / "da-go.csv")
    ways = tocdo.read_ways(a.duong.read_bytes()) if a.duong else []
    junctions = sidesigns.Junctions(ways) if ways else None
    every = len(signs(db, gone, merge=False))
    found, cams = signs(db, gone, junctions), cameras(db, gone)
    if gone:
        print("bỏ vì đã tháo:", len(signs(db, merge=False)) - every, "biển,", len(cameras(db)) - len(cams), "camera")
    print(f"gộp {every - len(found)} điểm trùng; {sum(bool(s[5] & HIDE) for s in found)} biển không vẽ vì của đường nhánh hoặc trùng chỗ")
    note = (f"Biển báo và camera, bản {meta['data_version']}, © Mapillary (CC BY-SA 4.0), "
            "những người đóng góp OpenStreetMap (ODbL). Dùng riêng, không phát hành.")
    limits = []
    if a.duong:
        net = tocdo.Network(ways)
        use, todo = tocdo.fills(net, tocdo.read_signs(db, seen / "toc-do.csv"), tocdo.read_override(seen / "toc-do-de.csv"))
        limits = tocdo.rows(net, use)
        km = sum(net.ways[w].length for w, _ in use) / 1000
        print(f"{len(limits)} đường có giới hạn suy từ biển, {km:.1f} km tính riêng từng chiều; {len(todo)} biển cần xem ảnh để điền tiếp")
        if a.can_soat:
            a.can_soat.write_text("lat,lon,kmh\n" + "".join(f"{s.lat},{s.lon},{s.kmh}\n" for s in todo), encoding="utf-8")
    a.out.write_bytes(pack(note, found, cams, limits))
    print(f"{len(found)} biển, {len(cams)} camera, {a.out.stat().st_size / 1024:.0f} KB")
    return every + len(cams)


if __name__ == "__main__":
    main()
