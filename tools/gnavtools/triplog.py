"""Tóm tắt tệp ghi chuyến của app `gnav ghi thông báo` (bài thử 5).

Dùng:  python -m gnavtools.triplog <tệp .zip hoặc .jsonl>

In ra: thời lượng, số bản ghi theo loại, độ trễ thông báo và vị trí (phát hiện app bị đóng băng),
khoảng trống giữa các nhịp `tick`, số bản cập nhật dẫn đường đọc được, kiểu mũi tên và mã ảnh lạ.
Không in nội dung thông báo hay toạ độ, để có thể dán kết quả vào báo cáo công khai.
"""
from __future__ import annotations

import io
import json
import re
import statistics
import sys
import zipfile
from collections import Counter
from dataclasses import dataclass, field

MAPS = "com.google.android.apps.maps"

# Giữ khớp với android/app/.../gmaps/Maneuver.kt
KNOWN_ICONS = {
    "cca684a23cd57755": "STRAIGHT",
    "b4c26271a8972dbf": "RIGHT",
    "d8706296ba78780d": "LEFT",
    "aac42869a3d170a7": "U_TURN",
    "a2aca830c40aeced": "ROUNDABOUT",
    "c7b60e9a41537a9a": "MERGE",
    "8087a198a2fc92cb": "CONTINUE",
    "e0f116589a821442": "DESTINATION",
}

_SEP = re.compile(r"\s+[·•]\s+")
_DIST = re.compile(r"^\d+(?:[.,]\d+)?\s*(?:km|m)$", re.I)
_CLOCK = re.compile(r"\d{1,2}:\d{2}")
_REROUTE = re.compile(r"^(?:rerouting|đang định tuyến lại|đang tìm lại đường)", re.I)


def _clean(s: str | None) -> str:
    return re.sub(r"\s+", " ", (s or "").replace("\u00a0", " ").replace("\u202f", " ")).strip()


def is_nav_update(r: dict) -> bool:
    """Cùng quy tắc với NavNotification.parse: thông báo dẫn đường đang chạy, có dòng phụ đọc được."""
    if r.get("pkg") != MAPS or r.get("category") != "navigation" or not r.get("ongoing"):
        return False
    ex = r.get("extras") or {}
    text, sub = _clean(ex.get("android.text")), _clean(ex.get("android.subText"))
    if not text or not sub:
        return False
    parts = _SEP.split(sub)
    return len(parts) >= 2 and (any(_DIST.match(p) for p in parts) or any(_CLOCK.search(p) for p in parts))


def is_rerouting(r: dict) -> bool:
    ex = r.get("extras") or {}
    return r.get("pkg") == MAPS and bool(r.get("ongoing")) and bool(_REROUTE.match(_clean(ex.get("android.text"))))


@dataclass
class Summary:
    session: dict = field(default_factory=dict)
    duration_s: float = 0.0
    types: Counter = field(default_factory=Counter)
    post_lag_s: list[float] = field(default_factory=list)
    loc_lag_s: list[float] = field(default_factory=list)
    tick_gaps_s: list[float] = field(default_factory=list)
    screen_on_ticks: int = 0
    nav_updates: int = 0
    rerouting: int = 0
    maps_other: int = 0
    maneuvers: Counter = field(default_factory=Counter)
    unknown_icons: Counter = field(default_factory=Counter)
    update_gaps_s: list[float] = field(default_factory=list)


def summarize(records: list[dict]) -> Summary:
    s = Summary()
    if not records:
        return s
    s.session = next((r for r in records if r.get("type") == "session_start"), {})
    s.duration_s = (records[-1]["t"] - records[0]["t"]) / 1000
    last_post = None
    for r in records:
        typ = r.get("type")
        s.types[typ] += 1
        if typ == "posted" and r.get("pkg") == MAPS:
            if r.get("post_time"):
                s.post_lag_s.append((r["t"] - r["post_time"]) / 1000)
            if is_nav_update(r):
                s.nav_updates += 1
                icon = r.get("large_icon")
                kind = KNOWN_ICONS.get(icon)
                s.maneuvers[kind or "UNKNOWN"] += 1
                if kind is None:
                    s.unknown_icons[icon] += 1
                if last_post is not None:
                    s.update_gaps_s.append((r["post_time"] - last_post) / 1000)
                last_post = r["post_time"]
            elif is_rerouting(r):
                s.rerouting += 1
            else:
                s.maps_other += 1
        elif typ == "location" and r.get("fix_time"):
            s.loc_lag_s.append((r["t"] - r["fix_time"]) / 1000)
        elif typ == "tick":
            if r.get("gap_ms") is not None:
                s.tick_gaps_s.append(r["gap_ms"] / 1000)
            s.screen_on_ticks += bool(r.get("screen_on"))
    return s


def load(path: str) -> list[list[dict]]:
    """Đọc .jsonl hoặc .zip (mỗi trip-*.jsonl trong zip là một chuyến)."""
    def parse(lines):
        return [json.loads(l) for l in lines if l.strip()]

    if path.endswith(".zip"):
        with zipfile.ZipFile(path) as z:
            names = sorted(n for n in z.namelist() if n.endswith(".jsonl"))
            return [parse(io.TextIOWrapper(z.open(n), encoding="utf-8")) for n in names]
    with open(path, encoding="utf-8") as f:
        return [parse(f)]


def _stats(xs: list[float]) -> str:
    if not xs:
        return "không có"
    return f"trung vị {statistics.median(xs):.1f} s, lớn nhất {max(xs):.1f} s (n={len(xs)})"


def report(s: Summary) -> str:
    sess = s.session
    ticks = s.types.get("tick", 0)
    out = [
        f"Thiết bị: {sess.get('device')} · Android {sess.get('android')} · app {sess.get('app_version', '?')}"
        f" · Maps {sess.get('maps_version')} · {sess.get('locale')}",
        f"Thời lượng: {s.duration_s / 60:.1f} phút",
        "Bản ghi: " + ", ".join(f"{k} {v}" for k, v in s.types.most_common()),
        f"Độ trễ thông báo Maps: {_stats(s.post_lag_s)}",
        f"Độ trễ vị trí: {_stats(s.loc_lag_s)}",
    ]
    if ticks:
        long_gaps = sum(g > 10 for g in s.tick_gaps_s)
        out.append(f"Nhịp tick: {ticks}, màn sáng ở {s.screen_on_ticks}; khoảng trống > 10 s: {long_gaps}; "
                   f"lớn nhất {max(s.tick_gaps_s, default=0):.0f} s")
    else:
        out.append("Nhịp tick: không có (bản app trước 0.1.3)")
    frozen = any(x > 10 for x in s.post_lag_s) or any(x > 30 for x in s.loc_lag_s)
    out.append("=> App BỊ ĐÓNG BĂNG ở một lúc nào đó" if frozen else "=> Không thấy đóng băng")
    out.append(f"Cập nhật dẫn đường: {s.nav_updates}; tìm lại đường: {s.rerouting}; thông báo Maps khác: {s.maps_other}")
    out.append(f"Khoảng giữa hai cập nhật: {_stats(s.update_gaps_s)}")
    out.append("Kiểu mũi tên: " + ", ".join(f"{k} {v}" for k, v in s.maneuvers.most_common()))
    if s.unknown_icons:
        out.append("Mã ảnh lạ (xem trong icons/): " + ", ".join(f"{k} ×{v}" for k, v in s.unknown_icons.most_common()))
    return "\n".join(out)


def main(argv: list[str]) -> int:
    if len(argv) != 2:
        print(__doc__)
        return 2
    for trip in load(argv[1]):
        print(report(summarize(trip)))
        print()
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
