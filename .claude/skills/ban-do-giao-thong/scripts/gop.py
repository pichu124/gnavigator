"""Gộp điểm ghi trên bản đồ, danh sách công an và điểm thấy trong ảnh đường phố thành một kho.

Mỗi điểm là một dict. Điểm bản đồ có nhom, loai, gia_tri, lat, lon, huong, duong, nguon, ngay, tin_cay, ma, ghi_chu;
điểm từ ảnh có tin, bien_phu, anh thay cho nguon, tin_cay. Chỗ hai nơi cùng ghi chỉ còn một điểm, `hai_noi` là True.
Điểm đã gộp không mang tên nguồn (kho dùng riêng); đưa cho người khác thì phải ghi công (xem SKILL.md).
Không suy số tốc độ của đường từ biển trong ảnh: đo trên đường đã có số thì chỉ khớp khoảng 3/10,
vì nhiều biển là của một làn, của nhánh ra hoặc của đường chạy song song.
"""
import collections
import math
import sys
from pathlib import Path

BIEN_M = 40  # cùng một biển: vị trí suy từ ảnh thường lệch 10-20 m
DEN_M = 40  # các cột đèn của một ngã tư
CAMERA_M = 60  # cùng một nút, giống ngưỡng của kho nguồn
NHOM_CAMERA_M = 50  # camera chỉ thấy trong ảnh, đứng cạnh nhau
TOC_DO = "giới hạn tốc độ"
TEN_CHUNG = {"bắt đầu khu đông dân cư": "khu đông dân cư", "dừng lại": "dừng lại (STOP)", "biển chỉ dẫn": "biển chỉ dẫn khác", "cảnh báo nguy hiểm": "nguy hiểm khác"}
KHU_DONG_DAN_CU = {"khu đông dân cư", "hết khu đông dân cư"}
LOP_OSM = {"cấm vượt": "Cấm xe, cấm vượt", "biển cấm khác": "Cấm xe, cấm vượt", "cấm đỗ": "Cấm dừng, cấm đỗ", "cấm dừng và đỗ": "Cấm dừng, cấm đỗ",
           "hạn chế chiều cao": "Hạn chế cao, nặng", "hạn chế tải trọng": "Hạn chế cao, nặng", "nguy hiểm khác": "Cảnh báo",
           "chưa rõ loại": "Biển chưa rõ loại", "biển phụ": "Biển chưa rõ loại"}
KIEU = ("hộp trên cần vươn", "cầu", "thân dài", "chưa rõ kiểu")


def ngoai_app(p):
    """Dừng khi thư mục ra nằm trong repo gnavigator: repo đó công khai, kho này thì không."""
    p = Path(p).resolve()
    for cha in (p, *p.parents):
        if (cha / "tools/gnavtools").exists():
            sys.exit(f"Dừng: {p} nằm trong repo gnavigator ({cha}).")
    return p


def cach(a, b):
    return math.hypot((a["lon"] - b["lon"]) * math.cos(math.radians(a["lat"])), a["lat"] - b["lat"]) * 111320


class Luoi:
    """Tìm nhanh các điểm ở gần. Ô rộng 0,001 độ, hơn mọi ngưỡng ở trên."""

    def __init__(self, diem=()):
        self.o = collections.defaultdict(list)
        for d in diem:
            self.them(d)

    def them(self, d):
        self.o[int(d["lat"] * 1000), int(d["lon"] * 1000)].append(d)

    def gan(self, d, m):
        """[(cách, điểm)] trong m mét, gần nhất trước."""
        y, x = int(d["lat"] * 1000), int(d["lon"] * 1000)
        r = [(cach(d, k), k) for i in (-1, 0, 1) for j in (-1, 0, 1) for k in self.o.get((y + i, x + j), ())]
        return sorted((z for z in r if z[0] <= m), key=lambda z: z[0])


def _bo_nguon(d, **them):
    return {k: v for k, v in d.items() if k not in ("nguon", "ma", "tin_cay", "nhom")} | them


def _lop(loai, nhom):
    return "Biển tốc độ" if loai == TOC_DO else "Khu đông dân cư" if loai in KHU_DONG_DAN_CU else nhom


def gop_bien(osm, anh):
    """Mọi biển (trừ đèn, camera). Một biển trong OSM chỉ ghép với một biển trong ảnh, cặp gần nhất trước."""
    ra, theo_loai = [], collections.defaultdict(Luoi)
    for a in anh:
        a = _bo_nguon(a, lop=_lop(a["loai"], a["nhom"]), hai_noi=False)
        ra.append(a)
        theo_loai[a["loai"], a["gia_tri"]].them(a)
    lop_anh = {a["loai"]: a["lop"] for a in ra}
    osm = [_bo_nguon(o, loai=TEN_CHUNG.get(o["loai"], o["loai"]), bien_phu="", anh="", tin="bản đồ", hai_noi=False) for o in osm]
    cap = sorted(((m, i, a) for i, o in enumerate(osm) for m, a in theo_loai[o["loai"], o["gia_tri"]].gan(o, BIEN_M)), key=lambda z: z[0])
    xong, dung = set(), set()
    for _, i, a in cap:
        if i not in xong and id(a) not in dung:
            xong.add(i)
            dung.add(id(a))
            a["hai_noi"] = True
    for i, o in enumerate(osm):
        if i not in xong:
            o["lop"] = _lop(o["loai"], LOP_OSM.get(o["loai"]) or lop_anh.get(o["loai"], "Hiệu lệnh, chỉ dẫn"))
            ra.append(o)
    return ra


def gop_den(osm, anh):
    """Mỗi ngã tư một chỗ, dù có nhiều cột đèn."""
    ra, luoi = [], Luoi()
    for d, noi in [(o, "bản đồ") for o in osm] + [(a, "ảnh") for a in anh]:
        co = luoi.gan(d, DEN_M)
        if co:
            c = co[0][1]
            c["noi"].add(noi)
            c["so_cot"] += 1
            c["duong"] = c["duong"] or d["duong"]
            c["anh"] = c["anh"] or d.get("anh", "")
            c["ngay"] = max(c["ngay"], d["ngay"])
        else:
            c = _bo_nguon(d, loai="đèn giao thông", lop="Đèn giao thông", noi={noi}, so_cot=1, anh=d.get("anh", ""), bien_phu="", tin="cao")
            ra.append(c)
            luoi.them(c)
    for c in ra:
        c["hai_noi"] = len(c.pop("noi")) == 2
    return ra


def _dem_kieu(ds):
    c = collections.Counter(d["loai"].removeprefix("camera ") for d in ds)
    return ", ".join(f"{c[k]} {k}" for k in KIEU if c[k]), next((k for k in KIEU if c[k]), "")


CONG_BO, CHUA_CHAC, NGOAI = "phạt nguội đã công bố", "phạt nguội dự kiến hoặc chưa chắc", "chưa có trong danh sách phạt nguội"
ANH_MO = "ảnh mờ, có thể không phải camera"


def gop_camera(chinh, thiet_bi):
    """Mỗi chỗ có camera một dòng. `chinh` là điểm công an công bố hoặc bản đồ ghi; `thiet_bi` là camera thấy trong ảnh."""
    cho, luoi = [], Luoi()
    # đáng tin nhất trước: công bố, rồi bản đồ ghi, rồi dự kiến hoặc chưa chắc
    for d in sorted(chinh, key=lambda d: -d["tin_cay"]):
        do = "tốc độ" in d["loai"]
        co = luoi.gan(d, CAMERA_M)
        if co:
            c = co[0][1]
            c["noi"].add(d["nguon"])
            c["do_toc_do"] |= do
            if c["loai"] == NGOAI and d["tin_cay"] < 2:
                c["loai"] = CHUA_CHAC
            continue
        loai = CONG_BO if d["tin_cay"] >= 3 else CHUA_CHAC if d["tin_cay"] < 2 else NGOAI
        c = _bo_nguon(d, loai=loai, do_toc_do=do, noi={d["nguon"]}, tb=[])
        cho.append(c)
        luoi.them(c)
    le = []
    for t in thiet_bi:
        co = luoi.gan(t, CAMERA_M)
        co[0][1]["tb"].append(t) if co else le.append(t)
    rieng = Luoi()
    for t in sorted(le, key=lambda t: KIEU.index(t["loai"].removeprefix("camera "))):
        co = rieng.gan(t, NHOM_CAMERA_M)
        if co:
            co[0][1]["tb"].append(t)
            continue
        c = _bo_nguon(t, loai=ANH_MO if t["loai"].endswith(KIEU[-1]) else NGOAI, do_toc_do=False, noi=set(), tb=[t])
        cho.append(c)
        rieng.them(c)
    for c in cho:
        tb = sorted(c.pop("tb"), key=lambda t: KIEU.index(t["loai"].removeprefix("camera ")))
        c["thay_trong_anh"], c["kieu"] = _dem_kieu(tb)
        c["anh"] = tb[0]["anh"] if tb else ""
        c["hai_noi"] = len(c.pop("noi")) + bool(tb) >= 2
        c["ngay"] = max([c["ngay"], *(t["ngay"] for t in tb)])
        c["duong"] = c["duong"] or next((t["duong"] for t in tb if t["duong"]), "")
    return cho
