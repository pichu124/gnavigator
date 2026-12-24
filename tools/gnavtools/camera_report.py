"""Tóm tắt kết quả định vị camera thành danh sách cần rà tay (Markdown).

    python -m gnavtools.camera_report located.csv
"""

from __future__ import annotations

import csv
import sys
from collections import Counter

ORDER = ["fixed", "exact", "clustered", "near", "landmark", "by_neighbors", "ambiguous", "not_found", "street_not_found", "manual", "line"]
LABEL = {
    "fixed": "toạ độ đọc tay trên bản đồ OSM",
    "exact": "khớp đúng một nút",
    "clustered": "khớp nhiều nút gần nhau (đường đôi)",
    "near": "hai đường không chung nút nhưng đi sát nhau",
    "landmark": "theo mốc có tên trong OSM",
    "by_neighbors": "chọn chỗ giao gần các điểm STT lân cận",
    "ambiguous": "giao nhau nhiều chỗ xa nhau",
    "not_found": "hai đường không có nút chung",
    "street_not_found": "không thấy tên đường trong OSM",
    "manual": "điểm chỉ có một tên (mốc, nút mang tên riêng)",
    "line": "camera theo tuyến",
}


def report(path: str) -> str:
    rows = list(csv.DictReader(open(path, encoding="utf-8")))
    counts = Counter(r["match"] for r in rows)
    out = [f"# Định vị camera: {path.rsplit('/', 1)[-1]}", "", f"Tổng: {len(rows)} điểm", ""]
    out += ["| Kết quả | Số điểm |", "|---|---:|"]
    for key in ORDER:
        if counts.get(key):
            out.append(f"| {key}: {LABEL[key]} | {counts[key]} |")
    check = [r for r in rows if r["match"] in {"near", "landmark", "by_neighbors", "fixed"}]
    if check:
        out += ["", "## Tự định vị, nên xem lại", "", "| STT | Vị trí (nguyên văn) | Kết quả | Toạ độ | Ghi chú |",
                "|---:|---|---|---|---|"]
        for r in check:
            out.append(f"| {r['site_id']} | {r['location']} | {r['match']} | {r['lat']},{r['lon']} | {r.get('note', '')} |")
    review = [r for r in rows if r["match"] not in {"exact", "clustered", "line", "near", "landmark", "by_neighbors", "fixed"}]
    if review:
        out += ["", "## Cần rà tay", "", "| STT | Vị trí (nguyên văn) | Kết quả | Ghi chú |", "|---:|---|---|---|"]
        for r in review:
            note = "; ".join(x for x in (r.get("note", ""), r.get("transcription_note", "")) if x)
            out.append(f"| {r['site_id']} | {r['location']} | {r['match']} | {note} |")
    return "\n".join(out) + "\n"


def main() -> None:
    sys.stdout.write(report(sys.argv[1]))


if __name__ == "__main__":
    main()
