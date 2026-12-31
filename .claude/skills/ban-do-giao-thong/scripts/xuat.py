"""Dựng kho "Bản đồ giao thông miền Bắc": trang bản đồ, bảng tính và cơ sở dữ liệu.

    python xuat.py --kho kho.sqlite --duong roads.bin --thi-tran towns.csv --nguon nguon --ra thư-mục

--kho và --duong do gnavtools (repo gnavigator) dựng từ bản đồ mới nhất; --nguon là điểm thấy trong ảnh,
nằm ở repo riêng tư.
"""
import argparse
import collections
import csv
import datetime
import gzip
import json
import math
import re
import sqlite3
from pathlib import Path

import duong
import gop

GOC = Path(__file__).resolve().parent
TEN = "ban-do-giao-thong"
XEM_ANH = "https://www.mapillary.com/app/?pKey="
CHAC = {"đã soát bằng mắt": "đã xem ảnh", "mắt": "đã xem ảnh", "máy lọc": "máy đọc, sai khoảng 1/100", "cao": "hơn 9/10 đúng", "vừa": "phần lớn đúng",
        "thấp": "hay nhầm, cần xem ảnh", "chưa chắc": "chưa chắc", "bản đồ": "có trên bản đồ, chưa thấy trong ảnh"}
# lớp vẽ nhiều điểm: tên, màu
LOP = [("Cấm rẽ, một chiều", "#b3122a"), ("Cấm xe, cấm vượt", "#d9480f"), ("Cấm theo giờ hoặc loại xe", "#a3195b"), ("Khu đông dân cư", "#1c58a8"),
       ("Biển báo có camera phạt", "#0b5fa5"), ("Cấm dừng, cấm đỗ", "#7a2fb5"), ("Hiệu lệnh, chỉ dẫn", "#1a72c4"), ("Cảnh báo", "#c78a00"),
       ("Hạn chế cao, nặng", "#8a5a34"), ("Đèn giao thông", "#1f8f4d"), ("Vạch và mũi tên", "#5d7a86"), ("Bảng chỉ hướng", "#2b6b66"),
       ("Bãi đỗ xe", "#3f51b5"), ("Biển chưa rõ loại", "#6d7b82")]
# lớp có thẻ riêng: tên, màu, bật sẵn
LOP_CHINH = [("Biển tốc độ", "#cf2030", 1), ("Camera phạt nguội đã công bố", "#7a2fb5", 1), ("Phạt nguội dự kiến hoặc chưa chắc", "#b07ad1", 0),
             ("Chỗ hay phạt tốc độ", "#e8590c", 1), ("Camera khác, kiểu hộp trên cần", "#1f6fd0", 1), ("Camera khác, kiểu cầu", "#1098ad", 0),
             ("Camera khác, thân dài hoặc chưa rõ", "#6d7b82", 0)]
CHI_TRONG_DU_LIEU = {"Rào chắn, thi công"}
CAN_XEM = "bản đồ ghi hai chiều, cần xem ảnh"


def _csv(path):
    with gzip.open(path, "rt", encoding="utf-8", newline="") as f:
        for r in csv.DictReader(f):
            r["lat"], r["lon"] = float(r["lat"]), float(r["lon"])
            r["huong"] = float(r["huong"]) if r["huong"] else None
            r["gia_tri"] = int(r["gia_tri"]) if r.get("gia_tri") else None
            r.setdefault("ghi_chu", "")
            r.setdefault("bien_phu", "")
            yield r


def doc_ban_do(path):
    db = sqlite3.connect(path)
    db.row_factory = sqlite3.Row
    r = collections.defaultdict(list)
    for d in map(dict, db.execute("select * from diem")):
        r[d["nhom"]].append(d)
    return r


def doc_anh(nguon):
    r = collections.defaultdict(list)
    for d in _csv(nguon / "toc-do-va-camera.csv.gz"):
        if d["loai"] in ("đọc nhầm", "không phải camera"):
            continue
        d["ghi_chu"] = ""
        r["camera" if d["nhom"] == "camera" else "tải trọng" if d["loai"] == "hạn chế tải trọng" else "biển"].append(d)
    for d in _csv(nguon / "bien-den-vach.csv.gz"):
        r["đèn" if d["nhom"] == "Đèn giao thông" else "biển"].append(d)
    # biển tải trọng từng bị đọc thành tốc độ: chỉ thêm chỗ chưa có
    co = gop.Luoi(d for d in r["biển"] if d["loai"] == "hạn chế tải trọng")
    r["biển"] += [{**d, "nhom": "Hạn chế cao, nặng"} for d in r.pop("tải trọng", []) if not co.gan(d, 20)]
    return r


def dem_lai(bd, anh, bien, den, camera):
    """Mọi điểm đã đọc phải còn trong kho, riêng hoặc đã ghép vào điểm khác. Thiếu một điểm là dừng."""
    ghep = sum(d["hai_noi"] for d in bien)
    muc = [("biển", len(bd["biển"]) + len(anh["biển"]), len(bien), ghep, len(bien) + ghep),
           ("cột đèn", len(bd["đèn"]) + len(anh["đèn"]), len(den), sum(d["so_cot"] - 1 for d in den), sum(d["so_cot"] for d in den))]
    tb = sum(int(x.split(" ", 1)[0]) for c in camera for x in c["thay_trong_anh"].split(", ") if x)
    cho_anh = sum(bool(c["thay_trong_anh"]) for c in camera)
    muc.append(("camera thấy trong ảnh", len(anh["camera"]), cho_anh, tb - cho_anh, tb))
    for ten, vao, _, _, con in muc:
        if vao != con:
            raise SystemExit(f"Dừng: {ten} bị rơi khi trộn, vào {vao} mà chỉ còn {con}.")
    return "Đếm lại, không rơi điểm nào: " + "; ".join(f"{ten}: vào {vao}, ra {ra}, ghép {g}" for ten, vao, ra, g, _ in muc)


class KhuVuc:
    def __init__(self, path):
        with open(path, encoding="utf-8", newline="") as f:
            self.tt = [("Hà Nội", 21.0285, 105.8542)] + [(r["name"], float(r["lat"]), float(r["lon"])) for r in csv.DictReader(f)]
        self.nho = {}

    def __call__(self, lat, lon):
        k = round(lat, 2), round(lon, 2)
        if k not in self.nho:
            m, n = min((math.hypot((k[1] - lo) * math.cos(math.radians(k[0])), k[0] - la) * 111.32, n) for n, la, lo in self.tt)
            self.nho[k] = n if m < 8 or n == "Hà Nội" and m < 18 else f"cách {n} {m:.0f} km"
        return self.nho[k]


def do_chac(d):
    c = CHAC.get(d.get("tin"), "")
    return "hai nơi cùng ghi" + (", " + c if d.get("tin") in ("mắt", "đã soát bằng mắt") else "") if d["hai_noi"] else c


def do_chac_camera(c):
    if c["loai"] == gop.ANH_MO:
        return "chưa chắc"
    if c["hai_noi"]:
        return "hai nơi cùng ghi" + (", đã xem ảnh" if c["anh"] else "")
    return "đã xem ảnh" if c["anh"] else {gop.CONG_BO: "đã công bố, chưa thấy trong ảnh", gop.CHUA_CHAC: "chưa chắc"}.get(c["loai"], CHAC["bản đồ"])


MA_BAN_DO = re.compile(r"[a-z_]+|[A-Z]{1,2}[.:].*|.*[=@].*")  # nhãn và mã biển của bản đồ, tên loại đã nói đủ


def sach_ghi_chu(d):
    g = d["ghi_chu"]
    return "" if MA_BAN_DO.fullmatch(g) else g.replace("OSM", "bản đồ")


def chum(ds, m):
    """Gom điểm nối nhau trong m mét."""
    ra = []
    for d in ds:
        dinh = [g for g in ra if any(gop.cach(d, q) < m for q in g)]
        ra = [g for g in ra if not any(g is h for h in dinh)] + [[d] + [q for g in dinh for q in g]]
    return ra


def duong_can_xem(bien):
    """Đường có ít nhất hai chỗ cắm cùng một số mà bản đồ chưa có số hoặc ghi số khác. [(đường, biển ghi, bản đồ ghi, số chỗ, biển mới nhất)]"""
    n = collections.defaultdict(list)
    for d in bien:
        if d["tin"] not in ("chưa chắc", "bản đồ") and d["duong"] and d["gia_tri"] > 15 and d["cap"] is not None and d["cap"] <= 9 and d["duong_ghi"] != d["gia_tri"]:
            n[d["duong"], d["gia_tri"], d["duong_ghi"]].append(d)
    ra = [(*k, len(chum(g, 40)), max(g, key=lambda d: d["ngay"])) for k, ds in n.items() for g in chum(ds, 5000)]
    return sorted((x for x in ra if x[3] >= 2), key=lambda x: (x[2] is not None, -x[3], x[0]))


def toc_do_theo_duong(ds, bien, khu):
    """Mỗi tên đường ở mỗi khu vực một dòng: số bản đồ ghi kèm km, km chưa có số, biển thấy ngoài đường."""
    r = collections.defaultdict(lambda: [collections.Counter(), 0.0, collections.Counter()])
    for w in ds:
        if w.ten and w.cap <= 9:
            x, y = w.diem[len(w.diem) // 2]
            o = r[w.ten, khu(y / 1e6, x / 1e6)]
            if w.tu_dau == duong.OSM_GHI:
                o[0][max(w.xuoi, w.nguoc)] += w.km()
            else:
                o[1] += w.km()
    for d in bien:
        if (d["duong"], d["khu_vuc"]) in r and d["tin"] != "chưa chắc":
            r[d["duong"], d["khu_vuc"]][2][d["gia_tri"]] += 1
    return [[t, k, ", ".join(f"{v} ({km:.1f} km)" for v, km in a.most_common()), round(sum(a.values()), 1), round(b, 1),
             ", ".join(f"{v} ({n} biển)" for v, n in c.most_common())] for (t, k), (a, b, c) in sorted(r.items())]


def dung(kho, roads, thi_tran, nguon):
    """Đọc mọi thứ, gộp, trả về dict các bảng."""
    khu, bd, anh = KhuVuc(thi_tran), doc_ban_do(kho), doc_anh(nguon)
    ghi_chu, ds = duong.doc(roads)
    tim = duong.TimDuong(ds)
    diem, den = gop.gop_bien(bd["biển"], anh["biển"]), gop.gop_den(bd["đèn"], anh["đèn"])
    camera = gop.gop_camera(bd["camera"], anh["camera"])
    print(dem_lai(bd, anh, diem, den, camera))
    diem += den
    phat = [gop._bo_nguon(d, tin="", anh="", bien_phu="", hai_noi=False) for d in bd["chỗ hay phạt"]]
    bien = [d for d in diem if d["lop"] == "Biển tốc độ" and d["gia_tri"]]
    for d in bien:
        w, d["duong_ghi"] = duong.khop_bien(tim, d["lon"], d["lat"], d["huong"])
        d["cap"] = w.cap if w else None
        d["duong"] = w.ten if w else d["duong"]
    for d in (*diem, *camera, *phat):
        d["khu_vuc"] = khu(d["lat"], d["lon"])
        d["ghi_chu"] = sach_ghi_chu(d)
    for d in diem:
        d["do_chac"] = do_chac(d)
    for c in camera:
        c["do_chac"] = do_chac_camera(c)
    for d in phat:
        d["do_chac"] = "vị trí gần đúng"
    return dict(ghi_chu=ghi_chu, ds=ds, tim=tim, diem=diem, camera=camera, phat=phat, bien=bien, can_xem=duong_can_xem(bien), theo_duong=toc_do_theo_duong(ds, bien, khu))


# ---------- cơ sở dữ liệu

COT = "lop loai gia_tri lat lon huong duong khu_vuc do_chac ngay ghi_chu bien_phu xem_anh".split()


def ghi_sqlite(k, path):
    path.unlink(missing_ok=True)
    db = sqlite3.connect(path)
    db.execute(f"create table diem ({', '.join(COT)})")
    db.executemany(f"insert into diem values ({','.join('?' * len(COT))})",
                   ([*(d.get(c) for c in COT[:-1]), XEM_ANH + d["anh"] if d["anh"] else ""] for d in k["diem"]))
    db.execute("create table camera (loai, do_toc_do, thay_trong_anh, lat, lon, duong, khu_vuc, do_chac, ngay, ghi_chu, xem_anh)")
    db.executemany("insert into camera values (?,?,?,?,?,?,?,?,?,?,?)", ([c["loai"], int(c["do_toc_do"]), c["thay_trong_anh"], c["lat"], c["lon"], c["duong"], c["khu_vuc"], c["do_chac"], c["ngay"], c["ghi_chu"],
                   XEM_ANH + c["anh"] if c["anh"] else ""] for c in k["camera"]))
    db.execute("create table cho_hay_phat (loi, lat, lon, duong, khu_vuc, do_chac, ngay, ghi_chu)")
    db.executemany("insert into cho_hay_phat values (?,?,?,?,?,?,?,?)", ([d["loai"], d["lat"], d["lon"], d["duong"], d["khu_vuc"], d["do_chac"], d["ngay"], d["ghi_chu"]] for d in k["phat"]))
    db.execute("create table toc_do_theo_duong (duong, khu_vuc, ban_do_ghi, km_co_so, km_chua_co_so, bien_thay_ngoai_duong)")
    db.executemany("insert into toc_do_theo_duong values (?,?,?,?,?,?)", k["theo_duong"])
    db.execute("create index theo_cho on diem (lat, lon)")
    db.commit()
    db.close()


# ---------- bảng tính

def ghi_xlsx(k, path, ngay):
    import xlsxwriter
    F = {"font_name": "Arial", "font_size": 10}
    wb = xlsxwriter.Workbook(path, {"strings_to_urls": False, "default_format_properties": F})
    dau = wb.add_format({**F, "bold": 1, "font_color": "white", "bg_color": "#37474F", "text_wrap": 1, "valign": "vcenter"})
    lk = wb.add_format({**F, "font_color": "#0563C1", "underline": 1})
    dam, to, xuong = wb.add_format({**F, "bold": 1}), wb.add_format({**F, "bold": 1, "font_size": 14}), wb.add_format({**F, "text_wrap": 1, "valign": "top"})
    so = wb.add_format({**F, "num_format": "#,##0"})
    dau_tien, dem = wb.add_worksheet("Đọc trước"), []

    def trang(ten, tieu_de, rong, dong, mo_ta):
        w = wb.add_worksheet(ten)
        w.set_row(0, 32)
        w.freeze_panes(1, 0)
        for c, (h, x) in enumerate(zip(tieu_de, rong)):
            w.write(0, c, h, dau)
            w.set_column(c, c, x)
        for i, r in enumerate(dong, 1):
            for c, v in enumerate(r):
                if isinstance(v, str) and v.startswith("https://"):
                    w.write_url(i, c, v, lk, "mở ảnh" if "mapillary" in v else "sửa bản đồ")
                elif v not in (None, ""):
                    w.write(i, c, v)
        w.autofilter(0, 0, max(1, len(dong)), len(tieu_de) - 1)
        dem.append((ten, mo_ta, len(dong)))

    anh = lambda d: XEM_ANH + d["anh"] if d["anh"] else ""
    sua = lambda d: f"https://www.openstreetmap.org/edit?editor=id#map=19/{d['lat']:.6f}/{d['lon']:.6f}"
    cho = lambda d: [round(d["lat"], 6), round(d["lon"], 6), anh(d)]
    thu_tu = lambda d: (d["duong"] == "", d["duong"], d["lat"])
    xep = [gop.CONG_BO, gop.CHUA_CHAC, gop.NGOAI, gop.ANH_MO]
    trang("Đường cần xem", ["Đường", "Khu vực", "Biển ghi (km/h)", "Bản đồ ghi (km/h)", "Số chỗ cắm biển", "Chụp gần nhất", "Vĩ độ", "Kinh độ", "Ảnh", "Sửa bản đồ"], [34, 24, 12, 14, 12, 14, 11, 11, 11, 13],
          [[t, d["khu_vuc"], v, g or "chưa có", n, d["ngay"], *cho(d), sua(d)] for t, v, g, n, d in k["can_xem"]], "Đường có từ hai chỗ cắm biển cùng số mà bản đồ chưa có số hoặc ghi khác")
    trang("Tốc độ theo đường", ["Đường", "Khu vực", "Bản đồ ghi (km/h)", "Km đã có số", "Km chưa có số", "Biển thấy ngoài đường (km/h)"], [38, 24, 40, 12, 12, 44], k["theo_duong"], "Mỗi con đường lớn có tên ở mỗi khu vực một dòng")
    trang("Camera", ["Loại", "Có đo tốc độ", "Ảnh thấy", "Đường", "Khu vực", "Độ chắc", "Ghi chú", "Ngày", "Vĩ độ", "Kinh độ", "Ảnh"], [36, 11, 34, 44, 24, 34, 30, 12, 11, 11, 11],
          [[c["loai"], "có" if c["do_toc_do"] else "", c["thay_trong_anh"] or "chưa thấy", c["duong"], c["khu_vuc"], c["do_chac"], c["ghi_chu"], c["ngay"], *cho(c)]
           for c in sorted(k["camera"], key=lambda c: (xep.index(c["loai"]), *thu_tu(c)))], "Mỗi chỗ có camera một dòng")
    trang("Chỗ hay phạt tốc độ", ["Lỗi", "Đường", "Khu vực", "Độ chắc", "Ghi chú", "Ngày", "Vĩ độ", "Kinh độ"], [22, 50, 24, 18, 60, 12, 11, 11],
          [[d["loai"], d["duong"], d["khu_vuc"], d["do_chac"], d["ghi_chu"], d["ngay"], d["lat"], d["lon"]] for d in k["phat"]], "Nơi công an hay bắn tốc độ, vị trí gần đúng")
    trang("Biển tốc độ", ["Số trên biển (km/h)", "Độ chắc", "Đường", "Khu vực", "Bản đồ ghi (km/h)", "Chụp gần nhất", "Vĩ độ", "Kinh độ", "Ảnh"], [12, 28, 34, 24, 14, 14, 11, 11, 11],
          [[d["gia_tri"], d["do_chac"], d["duong"], d["khu_vuc"], d["duong_ghi"], d["ngay"], *cho(d)] for d in sorted(k["bien"], key=thu_tu)], "Từng biển giới hạn tốc độ")
    for lop in ("Cấm rẽ, một chiều", "Cấm xe, cấm vượt", "Cấm dừng, cấm đỗ", "Khu đông dân cư", "Hiệu lệnh, chỉ dẫn", "Cảnh báo", "Hạn chế cao, nặng", "Đèn giao thông"):
        trang(lop, ["Loại", "Biển phụ", "Đường", "Khu vực", "Độ chắc", "Ghi chú", "Chụp gần nhất", "Vĩ độ", "Kinh độ", "Ảnh"], [32, 26, 34, 24, 26, 34, 14, 11, 11, 11],
              [[d["loai"], d["bien_phu"], d["duong"], d["khu_vuc"], d["do_chac"], d["ghi_chu"], d["ngay"], *cho(d)] for d in sorted((d for d in k["diem"] if d["lop"] == lop), key=lambda d: (d["loai"], *thu_tu(d)))], "")
    w = dau_tien
    w.set_column(0, 0, 30), w.set_column(1, 1, 78), w.set_column(2, 2, 12)
    w.write(0, 0, "Bản đồ giao thông miền Bắc", to)
    w.write(1, 0, f"Dựng ngày {ngay[8:]}/{ngay[5:7]}/{ngay[:4]}")
    for c, t in enumerate(("Trang", "Nội dung", "Số dòng")):
        w.write(3, c, t, dam)
    for i, (t, m, n) in enumerate(dem, 4):
        w.write_url(i, 0, f"internal:'{t}'!A1", lk, t)
        w.write(i, 1, m)
        w.write_formula(i, 2, f"=COUNTA('{t}'!A:A)-1", so, n)
    i = 5 + len(dem)
    w.write(i, 0, "Cần biết khi dùng", dam)
    for j, t in enumerate((
            "Dùng nội bộ để xem và thử, không chia sẻ ra ngoài.",
            "Số tốc độ của đường lấy từ bản đồ. Biển thấy trong ảnh không ghi đè lên số của đường, vì nhiều biển là của một làn, của nhánh ra hoặc của đường bên cạnh.",
            "Camera \"chưa có trong danh sách phạt nguội\" là camera có thật nhưng không rõ có phạt hay không.",
            "Ảnh chụp từ 2015 đến 2026, phần lớn năm 2025: biển ngoài đường có thể đã đổi. Đường chưa ai chụp thì trống, không có nghĩa là không có biển.",
            "Vạch kẻ đường, bảng chỉ hướng, bãi đỗ và rào chắn rất nhiều nên chỉ để trong file dữ liệu."), i + 1):
        w.merge_range(j, 0, j, 2, t, xuong)
        w.set_row(j, 30)
    wb.close()


# ---------- trang bản đồ

HINH = {"cấm đi ngược chiều": "n", "cấm đỗ ngày lẻ": "x/", "cấm đỗ ngày chẵn": "x/", "cấm xe tải và xe ba gác": "rtải", "yêu cầu xuống dắt xe": "rdắt", 'tốc độ ghi chữ "km/h" (thường ở cổng, hầm xe)': "rkm",
        "đường cụt": "qcụt", "cầu vượt hoặc hầm đi bộ": "qbộ", "đường cho người đi bộ": "bbộ", "tốc độ tối thiểu": "bmin", "làn hoặc đường cho xe đạp": "qđạp", "biển báo có camera phạt": "qcam",
        "cấm ô tô rẽ trái": "r↰", "cấm ô tô quay đầu": "r↶", "cấm ô tô rẽ trái và quay đầu": "r↰", "cấm rẽ phải và quay đầu": "r↱", "cấm xe taxi": "rtaxi", "cấm ô tô và xe máy": "rôtô", "cấm ô tô rẽ phải": "r↱",
        "cấm đi thẳng và rẽ": "r↑", "đường cấm": "r   ", "khu đông dân cư": "qkdc", "hết khu đông dân cư": "qhết", "dừng lại (STOP)": "rdừng", "làn hoặc đường cho xe máy, xe đạp": "qmáy",
        "làn hoặc đường cho ô tô và xe máy": "qôtô", "làn hoặc đường cho ô tô": "qôtô", "làn hoặc đường cho xe buýt": "qbuýt", "hạn chế chiều ngang": "rngang", "cấm xe đạp": "rđạp", "cấm bóp còi": "rcòi",
        "cấm xe khách": "rkhch", "cự ly tối thiểu giữa hai xe": "rcly", "đường cao tốc": "qctốc", "hết đường cao tốc": "qhết", "hết đường dành cho ô tô": "qhết", "bảng phụ (giờ cấm, ghi chú)": "gghi",
        "nhường đường": "tnhg", "cấm rẽ trái": "r↰", "cấm rẽ phải": "r↱", "cấm quay đầu": "r↶", "cấm rẽ trái và quay đầu": "r↰", "cấm đi thẳng": "r↑", "cấm rẽ trái và rẽ phải": "r↔", "đường một chiều": "q↑",
        "đường một chiều (mũi tên ngang)": "q↔", "cấm ô tô": "rôtô", "cấm xe tải": "rtải", "cấm xe tải và xe khách": "rtải", "cấm xe máy": "rmáy", "cấm xe máy và xe đạp": "rmáy", "cấm vượt": "rvượt",
        "cấm đỗ": "x/", "cấm dừng và đỗ": "x×", "hạn chế chiều cao": "rcao", "hạn chế tải trọng": "rtấn", "hạn chế chiều dài": "rdài", "đi về bên phải": "b↘", "đi về bên trái": "b↙", "vòng xuyến": "b↻",
        "chỗ quay đầu": "q↶", "chỉ được rẽ phải": "b↱", "chỉ được rẽ trái": "b↰", "đi thẳng": "b↑", "đi thẳng hoặc rẽ phải": "b↱", "đi thẳng hoặc rẽ trái": "b↰", "chỗ người đi bộ sang đường": "qbộ",
        "đường dành cho ô tô": "qôtô", "vạch sang đường": "v≡", "vạch dừng": "v━", "mũi tên làn: thẳng": "v↑", "mũi tên làn: thẳng hoặc phải": "v↱", "mũi tên làn: thẳng hoặc trái": "v↰", "mũi tên làn: trái": "v↰",
        "mũi tên làn: phải": "v↱", "mũi tên làn: trái hoặc phải": "v↔", "mũi tên làn: cả ba hướng": "v┿"}
HINH_LOP = {"Cảnh báo": "t!", "Đèn giao thông": "d", "Vạch và mũi tên": "v·", "Bảng chỉ hướng": "g", "Bãi đỗ xe": "qP", "Hiệu lệnh, chỉ dẫn": "b·", "Biển chưa rõ loại": "g?"}
BAC = {0: 0, 1: 0, 2: 0, 3: 0, 4: 1, 5: 1, 6: 1, 7: 1, 8: 2, 9: 2}  # cấp đường -> bậc vẽ; đường nhỏ là 3
DUNG_SAI = (14, 14, 8, 5)  # nét vẽ được lệch tối đa, đơn vị 1e-5 độ


def gon(p, t):
    """Bỏ bớt điểm của đường gấp khúc (Douglas-Peucker)."""
    giu, xep = {0, len(p) - 1}, [(0, len(p) - 1)]
    while xep:
        a, b = xep.pop()
        (x0, y0), (x1, y1) = p[a], p[b]
        dai, xa, i = math.hypot(x1 - x0, y1 - y0), 0, 0
        for j in range(a + 1, b):
            e = abs((x1 - x0) * (p[j][1] - y0) - (y1 - y0) * (p[j][0] - x0)) / dai if dai else math.hypot(p[j][0] - x0, p[j][1] - y0)
            if e > xa:
                xa, i = e, j
        if xa > t:
            giu.add(i)
            xep += [(a, i), (i, b)]
    return [p[i] for i in sorted(giu)]


def hieu_so(p):
    r = [*p[0]]
    for a, b in zip(p, p[1:]):
        r += [b[0] - a[0], b[1] - a[1]]
    return r


def b36(s):
    k, o = int(s), ""
    while k:
        k, r = divmod(k, 36)
        o = "0123456789abcdefghijklmnopqrstuvwxyz"[r] + o
    return o


def hoa(s):
    return s[:1].upper() + s[1:]


def lop_ve(d):
    """Các lớp trên bản đồ mà một điểm thuộc về (biển cấm có giờ hiện ở cả hai lớp)."""
    if d["loai"] == "biển báo có camera phạt":
        return ["Biển báo có camera phạt"]
    r = [d["lop"]]
    if d["lop"] in ("Cấm rẽ, một chiều", "Cấm xe, cấm vượt", "Cấm dừng, cấm đỗ") and (d["bien_phu"] or d["loai"].startswith(("cấm ô tô rẽ", "cấm ô tô quay"))):
        r.append("Cấm theo giờ hoặc loại xe")
    return r


def ghi_trang(k, path, ngay, nguon):
    chi_so = lambda: (lambda d: (d, lambda s: d.setdefault(s, len(d))))({})
    (N, n), (K, kh), (T, tx) = chi_so(), chi_so(), chi_so()
    tx(""), n("")
    thang = lambda s: f"{s[5:7]}/{s[:4]}" if len(s) >= 7 else ""
    P = []

    def diem(lop, so, d, tieu_de, *dong, mo=False):
        P.append([lop, so or 0, round(d["lon"], 5), round(d["lat"], 5), n(d["duong"]), d.get("duong_ghi") or 0, kh(d["khu_vuc"]), tx(tieu_de), tx("\n".join(filter(None, dong))), b36(d["anh"]) if d["anh"] else "", int(mo)])

    for d in k["bien"]:
        g, v = d["duong_ghi"], d["gia_tri"]
        diem(0, v, d, f"Biển {v} km/h", "Bản đồ chưa có số cho đường này" if g is None else f"Bản đồ cũng ghi {g}" if g == v else f"Bản đồ ghi {g}. Có thể là biển của một làn, nhánh ra hoặc đường bên cạnh, cần mở ảnh xem.",
             "Độ chắc: " + d["do_chac"], f"Ngày {thang(d['ngay'])}", mo=d["tin"] == "chưa chắc")
    for c in k["camera"]:
        lop = {gop.CONG_BO: 1, gop.CHUA_CHAC: 2}.get(c["loai"]) or {"hộp trên cần vươn": 4, "cầu": 5}.get(c["kieu"], 6)
        diem(lop, 0, c, "Camera " + c["loai"] if c["loai"] in (gop.CONG_BO, gop.CHUA_CHAC) else "Camera" if c["loai"] == gop.NGOAI else "Có thể là camera",
             "Có đo tốc độ" if c["do_toc_do"] else "", "Không có trong danh sách phạt nguội nên không rõ có phạt hay không" if c["loai"] == gop.NGOAI else "",
             f"Ảnh thấy: {c['thay_trong_anh']}" if c["thay_trong_anh"] else "", "Độ chắc: " + c["do_chac"], hoa(c["ghi_chu"]), f"Ngày {thang(c['ngay'])}", mo=c["loai"] == gop.ANH_MO)
    for d in k["phat"]:
        diem(3, 0, d, "Chỗ hay phạt: " + d["loai"], hoa(d["ghi_chu"]), "Độ chắc: " + d["do_chac"], f"Ngày {thang(d['ngay'])}")

    nhom = collections.defaultdict(list)
    for d in k["diem"]:
        if d["lop"] == "Biển tốc độ" and d["gia_tri"] or d["loai"].startswith("biển chữ (chỉ"):
            continue
        for lop in lop_ve(d):
            nhom["Hiệu lệnh, chỉ dẫn" if lop == "Biển tốc độ" else lop].append(d)
    G = []
    for ten, mau in LOP:
        ds = sorted(nhom.pop(ten, ()), key=lambda d: d["lon"])
        loai = [t for t, _ in collections.Counter(d["loai"] for d in ds).most_common()]
        thu, hay_nham, so, anh, X, Y = {t: i for i, t in enumerate(loai)}, {d["loai"] for d in ds if d["tin"] == "thấp"}, [], [], 0, 0
        for d in ds:
            x, y = round(d["lon"] * 1e5), round(d["lat"] * 1e5)
            chu = "\n".join(filter(None, (d["bien_phu"] and "Biển phụ: " + d["bien_phu"], hoa(d["ghi_chu"]) if d["ghi_chu"].startswith("bản đồ") else "",
                                          "Độ chắc: " + d["do_chac"])))
            so += [thu[d["loai"]], x - X, y - Y, max(0, (int(d["ngay"][:4]) - 2008) * 12 + int(d["ngay"][5:7]) - 1), n(d["duong"]), tx(chu)]
            X, Y = x, y
            anh.append(b36(d["anh"]) if d["anh"] else "")
        dem = collections.Counter(d["loai"] for d in ds)
        G.append({"n": ten, "c": mau, "t": [[t, HINH.get(t) or HINH_LOP.get(ten, "r·"), dem[t], int(t in hay_nham)] for t in loai], "p": so, "i": ",".join(anh) if any(anh) else ""})
    thua = set(nhom) - CHI_TRONG_DU_LIEU
    if thua:
        raise SystemExit(f"Lớp chưa có chỗ trên bản đồ: {thua}")

    gan = {q for p in P for _, q, _ in k["tim"].gan(p[2], p[3], 60)}
    R = []
    for q, w in enumerate(k["ds"]):
        bac = BAC.get(w.cap, 3 if q in gan or w.tu_dau == duong.OSM_GHI else None)
        if bac is None:
            continue
        p = gon([(round(x / 10), round(y / 10)) for x, y in w.diem], DUNG_SAI[bac])
        if len(p) > 1 and p[0] != p[1]:
            co_so = w.tu_dau != duong.KHONG_RO
            R.append([bac, n(w.ten), w.xuoi if co_so else 0, w.nguoc if co_so else 0, (w.co & 1) | 2 * (w.tu_dau == duong.MAC_DINH), *hieu_so(p)])
    with gzip.open(nguon / "duong-chua-ai-chup.json.gz", "rt") as f:
        U = [hieu_so(p) for p in (gon([(round(x * 1e5), round(y * 1e5)) for x, y in s], 12) for s in json.load(f)) if len(p) > 1]
    mot = collections.defaultdict(list)
    for d in k["diem"]:
        if d["ghi_chu"] == CAN_XEM and d["duong"]:
            mot[d["duong"], d["khu_vuc"]].append(d)
    O = sorted(([t, len(v), round(v[0]["lat"], 5), round(v[0]["lon"], 5), v0] for (t, v0), v in mot.items()), key=lambda r: (-r[1], r[0]))
    D = {"l": LOP_CHINH, "r": R, "p": P, "g": G, "u": U, "o": O, "w": [[t, v, g or 0, c, round(d["lat"], 5), round(d["lon"], 5), d["khu_vuc"]] for t, v, g, c, d in k["can_xem"]],
         "n": list(N), "k": list(K), "t": list(T), "ngay": f"{ngay[8:]}/{ngay[5:7]}/{ngay[:4]}"}
    js = json.dumps(D, ensure_ascii=False, separators=(",", ":")).replace("</", "<\\/")
    path.write_text((GOC / "trang.html").read_text(encoding="utf-8").replace("/*DATA*/", js), encoding="utf-8")


def tom_tat(k, ngay):
    c, l = collections.Counter(c["loai"] for c in k["camera"]), collections.Counter(d["lop"] for d in k["diem"])
    dai = [(w.km(), w.tu_dau) for w in k["ds"] if w.cap <= 9]
    so = lambda x: f"{x:,.0f}".replace(",", ".")
    dong = [("Đường lớn", f"{so(sum(m for m, _ in dai))} km, trong đó {so(sum(m for m, t in dai if t == duong.OSM_GHI))} km đã có số tốc độ"),
            ("Biển tốc độ", so(len(k["bien"]))), *((f"Chỗ có camera: {t}", so(c[t])) for t in (gop.CONG_BO, gop.CHUA_CHAC, gop.NGOAI, gop.ANH_MO)),
            ("Chỗ hay phạt tốc độ", str(len(k["phat"]))), *((t, so(v)) for t, v in l.most_common() if t != "Biển tốc độ"),
            ("Hai nơi cùng ghi", f"{sum(d['hai_noi'] for d in k['diem'])} biển, đèn; {sum(x['hai_noi'] for x in k['camera'])} chỗ camera"),
            ("Đường cần xem", str(len(k["can_xem"])))]
    return f"Bản đồ giao thông miền Bắc, dựng ngày {ngay[8:]}/{ngay[5:7]}/{ngay[:4]}.\n\n| Trong kho | Số lượng |\n|---|---:|\n" + "".join(f"| {a} | {b} |\n" for a, b in dong)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    for a in ("--kho", "--duong", "--thi-tran", "--nguon", "--ra"):
        ap.add_argument(a, required=True, type=Path)
    a = ap.parse_args()
    ra, ngay = gop.ngoai_app(a.ra), str(datetime.datetime.now(datetime.timezone(datetime.timedelta(hours=7))).date())
    ra.mkdir(parents=True, exist_ok=True)
    k = dung(a.kho, a.duong, a.thi_tran, a.nguon)
    ghi_sqlite(k, ra / f"{TEN}.sqlite")
    ghi_xlsx(k, ra / f"{TEN}.xlsx", ngay)
    ghi_trang(k, ra / f"{TEN}.html", ngay, a.nguon)
    (ra / "tom-tat.md").write_text(tom_tat(k, ngay), encoding="utf-8")
    print((ra / "tom-tat.md").read_text(encoding="utf-8"))


if __name__ == "__main__":
    main()
