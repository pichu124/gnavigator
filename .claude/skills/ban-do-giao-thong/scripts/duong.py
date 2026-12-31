"""Đọc roads.bin: đường, giới hạn tốc độ và hướng đi trong OpenStreetMap. Định dạng mô tả ở gnavtools/roadsdb.py của repo gnavigator."""
import collections
import math
import struct
from dataclasses import dataclass

MOT_CHIEU = 1
KHONG_RO, MAC_DINH, OSM_GHI = 0, 1, 2  # số lấy từ đâu


@dataclass(slots=True)
class Duong:
    ten: str
    co: int
    cap: int  # 0 cao tốc ... 9 nhánh của đường cấp ba, từ 10 là đường nhỏ
    xuoi: int
    nguoc: int
    tu_dau: int
    diem: list  # [(kinh độ x 1e6, vĩ độ x 1e6)]

    def km(self):
        kx = math.cos(math.radians(self.diem[0][1] / 1e6))
        return sum(math.hypot((a[0] - b[0]) * kx, a[1] - b[1]) for a, b in zip(self.diem, self.diem[1:])) * .11132 / 1000


def doc(path):
    """(ghi chú nguồn, [Duong])"""
    b = open(path, "rb").read()
    if b[:4] != b"GNRD" or struct.unpack_from(">H", b, 4)[0] != 2:
        raise SystemExit(f"{path}: không phải roads.bin đời 2")
    o = 6

    def chuoi():
        nonlocal o
        n = struct.unpack_from(">H", b, o)[0]
        o += 2 + n
        return b[o - n:o].decode()

    def dem():
        nonlocal o
        o += 4
        return struct.unpack_from(">I", b, o - 4)[0]

    ghi_chu = chuoi()
    ten = [chuoi() for _ in range(dem())]
    ds = []
    for _ in range(dem()):
        nm, co, _tang, cap, xuoi, nguoc, _mf, _mb, tu, _mc, k = struct.unpack_from(">IBbBBBBBBBH", b, o)
        la, lo = struct.unpack_from(">ii", b, o + 15)
        d = struct.unpack_from(f">{2 * (k - 1)}h", b, o + 23)
        o += 23 + 4 * (k - 1)
        p = [(lo, la)]
        for j in range(k - 1):
            la += d[2 * j]
            lo += d[2 * j + 1]
            p.append((lo, la))
        ds.append(Duong(ten[nm], co, cap, xuoi, nguoc, tu, p))
    return ghi_chu, ds


class TimDuong:
    def __init__(self, ds):
        self.ds, self.o = ds, collections.defaultdict(list)
        for q, w in enumerate(ds):
            for (x0, y0), (x1, y1) in zip(w.diem, w.diem[1:]):
                for gx in range(min(x0, x1) // 1000, max(x0, x1) // 1000 + 1):
                    for gy in range(min(y0, y1) // 1000, max(y0, y1) // 1000 + 1):
                        self.o[gx, gy].append((q, x0, y0, x1, y1))

    def gan(self, lon, lat, r):
        """[(cách mét, số thứ tự đường, hướng xuôi của đoạn)], gần nhất trước."""
        kx, ky = .11132 * math.cos(math.radians(lat)), .11132
        x, y, tot = lon * 1e6, lat * 1e6, {}
        for gx in range(int(x // 1000) - 1, int(x // 1000) + 2):
            for gy in range(int(y // 1000) - 1, int(y // 1000) + 2):
                for q, x0, y0, x1, y1 in self.o.get((gx, gy), ()):
                    ax, ay = (x0 - x) * kx, (y0 - y) * ky
                    dx, dy = (x1 - x0) * kx, (y1 - y0) * ky
                    dai = dx * dx + dy * dy
                    t = max(0, min(1, -(ax * dx + ay * dy) / dai)) if dai else 0
                    d = math.hypot(ax + t * dx, ay + t * dy)
                    if d < r and d < tot.get(q, (1e9,))[0]:
                        tot[q] = (d, q, math.degrees(math.atan2(dx, dy)) % 360)
        return sorted(tot.values())


def lech(a, b):
    return abs((a - b + 180) % 360 - 180)


def khop_bien(tim, lon, lat, huong):
    """(đường mà biển thuộc về, số OSM ghi cho chiều nhìn thấy biển hoặc None). `huong` là hướng mặt biển quay về."""
    g = tim.gan(lon, lat, 35)
    if not g:
        return None, None
    # đường chính gần hơn đường nhỏ, và biển phải nằm dọc theo đường
    def diem(z):
        doc = huong is None or min(lech(huong, z[2]), lech(huong, z[2] + 180)) < 35
        return z[0] + (0 if tim.ds[z[1]].cap <= 9 else 12) + (0 if doc else 15)
    _, q, a = min(g, key=diem)
    w = tim.ds[q]
    if w.tu_dau != OSM_GHI:
        return w, None
    xuoi = huong is None or lech(huong, a + 180) <= 90 or w.co & MOT_CHIEU
    return w, (w.xuoi if xuoi else w.nguoc) or None
