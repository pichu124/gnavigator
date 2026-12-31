"""Thêm điểm quét mới vào kho nguồn: giữ mọi dòng cũ, dòng trùng `ma` thì thay bằng dòng mới.

    python them.py quet-moi.csv <repo riêng tư>/ban-do-giao-thong/nguon

Dòng đầu của file mới phải có đúng các cột của một trong hai file .csv.gz trong nguon; máy tự chọn file theo cột.
"""
import csv
import gzip
import io
import sys
from pathlib import Path

import gop


def _doc(b):
    r = list(csv.reader(io.StringIO(b.decode("utf-8-sig"), newline="")))
    return r[0], [x for x in r[1:] if x]


def them(moi, nguon):
    """(tên file đã sửa, số dòng thêm, số dòng thay, tổng số dòng)"""
    cot, dong = _doc(Path(moi).read_bytes())
    for f in sorted(Path(nguon).glob("*.csv.gz")):
        cot_cu, cu = _doc(gzip.decompress(f.read_bytes()))
        if cot_cu == cot:
            break
    else:
        sys.exit(f"Dừng: {moi} không có đúng các cột của file nào trong {nguon}.")
    ma, can = cot.index("ma"), [cot.index(c) for c in ("loai", "lat", "lon", "ma")]
    for i, r in enumerate(dong, 2):
        if len(r) != len(cot) or not all(r[c] for c in can):
            sys.exit(f"Dừng: {moi} dòng {i} thiếu loại, toạ độ hoặc mã.")
    ma_moi, ma_cu = {r[ma] for r in dong}, {r[ma] for r in cu}
    tat_ca = [r for r in cu if r[ma] not in ma_moi] + dong
    b = io.StringIO()
    csv.writer(b, lineterminator="\n").writerows([cot, *tat_ca])
    f.write_bytes(gzip.compress(b.getvalue().encode(), 9, mtime=0))
    return f.name, len(ma_moi - ma_cu), len(ma_moi & ma_cu), len(tat_ca)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    print("{}: thêm {} dòng, thay {} dòng, có tất cả {} dòng".format(*them(sys.argv[1], gop.ngoai_app(sys.argv[2]))))
