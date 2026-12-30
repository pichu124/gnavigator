"""Chuyển bảng camera của bộ dữ liệu mở vn-road-data (ODbL 1.0) sang CSV mà roadsdb đọc được.

    python -m gnavtools.vnroad vn_official.tsv sources.tsv --bbox 102.0,19.85,108.3,23.5 \
        --version "vn-road-data 72f11ab (27/12/2026), ODbL 1.0" --skip hanoi-1/67 --out data/cameras/vn-road-data/2026-12-27.csv

Bảng gốc: https://github.com/vungoduyhd/vn-road-data (Tools/cameras). Mỗi điểm giữ nguồn công an gốc của nó.
"""

from __future__ import annotations

import argparse
import csv
import re
from pathlib import Path

from .cameras import OUTPUT_COLUMNS
from .geo import BBox, in_bbox, parse_bbox

TYPES = {"speedCamera": "đo tốc độ", "redLightCamera": "đèn đỏ", "trafficCamera": "phạt nguội"}
# Danh sách dự kiến của Hà Nội; bảng gốc không phân biệt với danh sách đang chạy.
PLANNED = {"hanoi-2"}
# Danh sách công bố trước năm này có thể đã đổi nhiều, nên đánh dấu chưa chắc.
OLD_BEFORE = "2023"
_REMARK = re.compile(r"\s*\([^()]*\b(red light|camera|cameras|coordinates|helmet|stopping|forbidden|street|house number|signs)\b[^()]*\)")


def _table(path: Path) -> list[dict[str, str]]:
    with path.open(encoding="utf-8", newline="") as f:
        lines = [line for line in f if line.strip() and not line.startswith("#")]
    return list(csv.DictReader(lines, delimiter="\t", quoting=csv.QUOTE_NONE))


def convert(cameras: Path, sources: Path, bbox: BBox, skip: set[str], version: str, out: Path) -> int:
    origin = {r["key"]: r for r in _table(sources)}
    n = 0
    with out.open("w", encoding="utf-8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=OUTPUT_COLUMNS, restval="", lineterminator="\n")
        writer.writeheader()
        for r in _table(cameras):
            if r["source"] in skip or not in_bbox((float(r["lon"]), float(r["lat"])), bbox):
                continue
            key = r["source"].split("/")[0]
            src = origin[key]
            writer.writerow({
                "site_id": r["source"],
                "location": _REMARK.sub("", r["name"]).removeprefix("Đo tốc độ: ").strip(),
                "camera_type": TYPES[r["kind"]],
                "source": f"{src['authority']}: {src['address']} (toạ độ: {version})",
                "source_date": src["date"],
                "status": "planned" if key in PLANNED else "unsure" if src["date"] < OLD_BEFORE else "",
                "heading": r["heading"],
                "site_kind": "point",
                "lat": r["lat"],
                "lon": r["lon"],
                "match": "fixed",
            })
            n += 1
    return n


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("cameras", type=Path)
    ap.add_argument("sources", type=Path)
    ap.add_argument("--bbox", required=True, type=parse_bbox)
    ap.add_argument("--version", required=True, help="tên và phiên bản bộ dữ liệu, ghi vào cột source")
    ap.add_argument("--skip", action="append", default=[], help="mã điểm bỏ qua, ví dụ hanoi-1/67")
    ap.add_argument("--out", required=True, type=Path)
    args = ap.parse_args(argv)
    print(convert(args.cameras, args.sources, args.bbox, set(args.skip), args.version, args.out), "điểm")


if __name__ == "__main__":
    main()
