"""Tìm biển, camera mới trên Mapillary kể từ lần quét trước, đọc bằng bộ nhận dạng, xếp tờ để soát bằng mắt.

    python quet_moi.py quet <kho> <tạm> <maps>     hỏi Mapillary từng ô có điểm (khoảng 20 phút; dừng giữa chừng thì chạy lại, nó đi tiếp)
    python quet_moi.py doc  <kho> <tạm> <maps>     cắt ảnh, đọc tên những thứ mới; bộ nhận dạng có bản mới thì đọc lại cả ảnh cũ
    python quet_moi.py to   <kho> <tạm> <maps>     xếp tờ: to-*.png (biển sẽ thêm), nham-*.png (biển đã có mà máy gọi tên khác)
    python quet_moi.py ghi  <kho> <tạm> <maps>     sau khi soát: ra <tạm>/bien.csv, tocdo.csv, xoa.txt và ghi sổ những thứ đã xem

<kho>: bản clone repo riêng tư traffic-sign-detector; <maps>: bản clone maps-collector; <tạm>: thư mục ngoài repo này.
Kết quả soát ghi vào <tạm>/soat.json: {"da_soat": <số mục đã nhìn>, "bo": "3 7-9", "doi": {"tên đúng": "12 15"}}; số là số dưới ảnh,
không nhắc tới là giữ tên máy đọc. Tờ nham-*.png ghi vào soat-nham.json cùng kiểu, không nhắc tới là tên cũ đúng. da_soat phải bằng số mục, để không lỡ ghi thứ chưa ai nhìn.
Cần: opencv-python-headless, torch, pillow, requests. Khoá Mapillary do máy chủ trung gian gắn vào.
"""
import base64
import collections
import concurrent.futures as cf
import csv
import datetime
import gzip
import io
import json
import math
import os
import re
import sqlite3
import sys
import threading
import time
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "ban-do-giao-thong/scripts"))
import gop  # noqa: E402

API = "https://graph.mapillary.com/"
KHONG_TEN = ("object--traffic-sign--front", "general--traffic-sign--g1")
GAN_M = 25
NGUONG = .8
NHO_1024 = 60       # biển nhỏ hơn mức này trên ảnh 1024 thì cắt từ ảnh gốc. Đo 02/01/2027, ảnh chưa học: dưới 30 điểm ảnh đúng 76% -> 95%
CHAC = .9           # biển đang có trong kho mà máy gọi tên khác: chắc tới mức này mới đưa ra xem
# Loại app không báo, có ở khắp nơi: nhận theo máy, không xếp vào tờ.
KHOI_SOAT = ("biển chữ", "bảng mũi tên", "bảng phụ", "đi về bên", "cầu vượt hoặc hầm", "chỗ người đi bộ", "cấm đỗ", "cấm dừng", "đường một chiều",
             "cấm đi ngược", "giao với đường nhánh", "cấm người đi bộ", "chỗ quay đầu", "vòng xuyến", "tốc độ ghi chữ", "đường dây điện", "sắp có người",
             "giao nhau", "ngã ba", "làn hoặc", "cấm bóp còi", "cấm xe đạp", "cấm xe thô sơ")
# Máy đọc các loại này đúng khoảng 9 lần trong 10 trở lên, đo bằng 12 ảnh mỗi loại.
TIN_CAO = ("chỗ người đi bộ sang đường", "chỗ quay đầu", "cấm dừng và đỗ", "cấm đi ngược chiều", "cấm đỗ", "cấm đỗ ngày lẻ", "cầu vượt hoặc hầm đi bộ",
           "đi về bên phải", "đường một chiều", "đường một chiều (mũi tên ngang)", "ngã ba", "bảng mũi tên chỉ hướng", "đường dây điện phía trên",
           "làn hoặc đường cho ô tô", "vòng xuyến", "giao với đường nhánh")
KIEU_CAMERA = {"cầu": "camera cầu", "hộp trên cần": "camera hộp trên cần vươn", "thân dài": "camera thân dài"}
_rieng = threading.local()


def so(s):
    """'3 7-9' → [3, 7, 8, 9]"""
    return [k for p in s.split() for a, _, b in [p.partition("-")] for k in range(int(a), int(b or a) + 1)]


def tin(ten):
    return "cao" if ten in TIN_CAO else "thấp" if ten.startswith("biển chữ (chỉ hướng") else "vừa"


class Gan:
    """Tra 'cùng loại trong 25 m đã có chưa'."""

    def __init__(self):
        self.o = collections.defaultdict(list)

    def them(self, loai, lat, lon):
        self.o[loai, int(lat * 3000), int(lon * 3000)].append((lat, lon))

    def co(self, loai, lat, lon, m=GAN_M):
        y, x, k = int(lat * 3000), int(lon * 3000), math.cos(math.radians(lat))
        return any(math.hypot((q - lon) * k, p - lat) * 111320 < m
                   for i in (-1, 0, 1) for j in (-1, 0, 1) for p, q in self.o.get((loai, y + i, x + j), ()))


def doc_nguon(kho):
    def doc(f):
        with gzip.open(Path(kho) / "ban-do-giao-thong/nguon" / f, "rt", encoding="utf-8-sig", newline="") as t:
            return list(csv.DictReader(t))
    return doc("bien-den-vach.csv.gz"), doc("toc-do-va-camera.csv.gz")


def gan_tu_nguon(bien, tocdo):
    g = Gan()
    for r in bien:
        g.them(r["loai"], float(r["lat"]), float(r["lon"]))
    for r in tocdo:
        p = float(r["lat"]), float(r["lon"])
        g.them("camera" if r["nhom"] == "camera" else f"tốc độ {r['gia_tri']}" if r["loai"] == "giới hạn tốc độ" else r["loai"], *p)
        if r["loai"] in ("đọc nhầm", "hạn chế tải trọng"):
            g.them("tốc độ đã xem", *p)  # đã soát là không phải biển tốc độ
    return g


def da_co(g, ten, lat, lon):
    return g.co("camera" if ten.startswith("camera") else ten, lat, lon) or (ten.startswith("tốc độ ") and g.co("tốc độ đã xem", lat, lon))


def so_da_xem(kho):
    """{mã: ngày Mapillary thấy lần cuối, lúc mình xem}. Ngày trống: xem từ trước khi sổ có ghi ngày."""
    s, thu = {}, Path(kho) / "ban-do-giao-thong/da-quet"
    for f in thu.glob("*.txt.gz"):
        with gzip.open(f, "rt") as t:
            s.update(dict.fromkeys(t.read().split(), ""))
    if (thu / "vat.csv.gz").exists():
        with gzip.open(thu / "vat.csv.gz", "rt") as t:
            s.update(csv.reader(t))
    return s


def mat_bo(kho):
    """{(mã, tên)} mắt đã xem và bỏ: máy gọi lại đúng tên đó thì không bắt xem nữa."""
    f = Path(kho) / "ban-do-giao-thong/da-quet/mat-bo.csv"
    return {tuple(x) for x in csv.reader(f.read_text(encoding="utf-8").splitlines())} if f.exists() else set()


def doc_moc(kho):
    """Lần cập nhật gần nhất: {"ngay", "mo_hinh": phiên bản bộ nhận dạng đã đọc lại hết ảnh cũ}."""
    f = Path(kho) / "ban-do-giao-thong/da-quet/moc.json"
    return json.loads(f.read_text(encoding="utf-8")) if f.exists() else {}


def ghi_moc(kho, **k):
    f = Path(kho) / "ban-do-giao-thong/da-quet/moc.json"
    f.parent.mkdir(parents=True, exist_ok=True)
    f.write_text(json.dumps({**doc_moc(kho), **k}, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")


def phien_ban(kho):
    """Phiên bản đầu tiên mang đúng các mô hình đang dùng. Phiên bản chỉ sửa nhãn không tính là bộ nhận dạng mới."""
    nk = json.loads((Path(kho) / "nhat-ky.json").read_text(encoding="utf-8"))
    k = len(nk) - 1
    while k and nk[k].get("mo_hinh") and nk[k - 1].get("mo_hinh") == nk[k]["mo_hinh"]:
        k -= 1
    return nk[k]["phien_ban"]


def dong(p):
    """Đọc jsonl; dòng cuối có thể dở dang nếu lần trước bị ngắt."""
    if Path(p).exists():
        with open(p, encoding="utf-8") as f:
            for d in f:
                try:
                    yield json.loads(d)
                except ValueError:
                    pass


def lay(url, **p):
    import requests
    if not hasattr(_rieng, "s"):
        _rieng.s = requests.Session()
    return _rieng.s.get(url, params=p or None, timeout=60)


# --- quét ---------------------------------------------------------------------------------------------------------------

def quet(kho, tam, maps):
    """Mapillary cắt bớt kết quả ở ô đông mà không báo: ô trả trên 300 vật thì chia bốn, tới cỡ 0,0006 độ."""
    giu = re.compile(r"regulatory|warning|information|object--cctv|object--traffic-sign--front|general--traffic-sign")
    db = sqlite3.connect(f"{(Path(maps) / 'app/maps.sqlite').resolve().as_uri()}?mode=ro", uri=True)
    o = sorted(divmod(c, 100000) for c, in db.execute("SELECT cell FROM point UNION SELECT cell FROM camera"))
    xong = {tuple(x) for x in dong(tam / "xong.jsonl")}
    todo = [c for c in o if c not in xong]
    khoa, nghi, con, hong, dem = threading.Lock(), [0.0], {c: 1 for c in todo}, set(), collections.Counter()
    ra, so_xong = open(tam / "thay.jsonl", "a"), open(tam / "xong.jsonl", "a")

    def hoi(b):
        for k in range(30):
            try:
                while time.time() < nghi[0]:
                    time.sleep(2)
                r = lay(API + "map_features", fields="id,object_value,geometry,aligned_direction,first_seen_at,last_seen_at", limit=2000,
                        bbox=",".join(f"{v:.6f}" for v in b))
                if r.status_code == 403 or max(json.loads(r.headers.get("X-App-Usage", "{}")).values(), default=0) >= 80:
                    nghi[0] = time.time() + 60  # sắp hoặc đã quá mức cho phép
                if r.status_code == 200 and "data" in r.json():
                    return r.json()["data"]
            except Exception as e:  # noqa: BLE001 - mạng chập chờn thì thử lại
                dem[type(e).__name__] += 1
            time.sleep(1.5 * min(k + 1, 10))
        return None

    def viec(c, b):
        d, w, chia = hoi(b), b[2] - b[0], []
        if w > .0007 and (d is None or len(d) > 300):
            x, y = (b[0] + b[2]) / 2, (b[1] + b[3]) / 2
            chia = [(b[0], b[1], x, y), (x, b[1], b[2], y), (b[0], y, x, b[3]), (x, y, b[2], b[3])]
        with khoa:
            for r in d or []:
                if giu.match(r["object_value"]):
                    ra.write(json.dumps(r) + "\n")
            if d is None and not chia:
                hong.add(c)
            con[c] += len(chia) - 1
            if con[c] == 0 and c not in hong:
                ra.flush()
                so_xong.write(json.dumps(c) + "\n")
                so_xong.flush()
                dem["ô xong"] += 1
        return [(c, q) for q in chia]

    print(len(o), "ô, còn", len(todo), flush=True)
    t = nhac = time.time()
    with cf.ThreadPoolExecutor(80) as ex:
        it, cho = iter(todo), set()
        while True:
            while len(cho) < 140 and (c := next(it, None)):
                y, x = c[0] / 100, c[1] / 100
                cho.add(ex.submit(viec, c, (x, y, x + .01, y + .01)))
            if not cho:
                break
            da, cho = cf.wait(cho, return_when=cf.FIRST_COMPLETED)
            cho |= {ex.submit(viec, *a) for f in da for a in f.result()}
            if time.time() > nhac + 60:
                nhac = time.time()
                print(round(nhac - t), "s", dict(dem), flush=True)
    print("XONG", dict(dem), "ô hỏng", len(hong))
    if hong:
        sys.exit("Còn ô hỏng: chạy lại lệnh này.")


# --- đọc ----------------------------------------------------------------------------------------------------------------

def _so_vi(b, i):
    n = s = 0
    while True:
        c = b[i]
        i += 1
        n |= (c & 127) << s
        s += 7
        if c < 128:
            return n, i


def _truong(b):
    i = 0
    while i < len(b):
        k, i = _so_vi(b, i)
        if k & 7 == 0:
            v, i = _so_vi(b, i)
        elif k & 7 == 2:
            n, i = _so_vi(b, i)
            v = b[i:i + n]
            i += n
        else:
            raise ValueError(k)
        yield k >> 3, v


def khung(g):
    """Khung (x0, y0, x1, y1) theo tỉ lệ ảnh, từ hình dạng Mapillary trả về (ô vector tile, base64)."""
    lop = next(v for k, v in _truong(base64.b64decode(g)) if k == 3)
    rong, xy = 4096, []
    for k, v in _truong(lop):
        if k == 5:
            rong = v
    for k, v in _truong(lop):
        if k != 2:
            continue
        geo, i, a = next(w for q, w in _truong(v) if q == 4), 0, []
        while i < len(geo):
            n, i = _so_vi(geo, i)
            a.append(n)
        i = x = y = 0
        while i < len(a):
            lenh, n = a[i] & 7, a[i] >> 3
            i += 1
            if lenh == 7:
                continue
            for _ in range(n):
                x += (a[i] >> 1) ^ -(a[i] & 1)
                y += (a[i + 1] >> 1) ^ -(a[i + 1] & 1)
                i += 2
                xy.append((x, y))
    return [min(p[0] for p in xy) / rong, min(p[1] for p in xy) / rong, max(p[0] for p in xy) / rong, max(p[1] for p in xy) / rong]


def ten_goc(kho):
    """Hàm: loại của Mapillary → (có đáng xem không, tên Việt hoặc None)."""
    sys.path.insert(0, str(Path(kho) / "ma-quet-cu"))
    import vi

    def ten(v):
        if v in KHONG_TEN:
            return True, None
        m = re.match(r"regulatory--maximum-speed-limit-(\d+)--", v)
        t = f"tốc độ {m[1]}" if m else "camera" if "cctv" in v else (vi.name(v) or (0, None))[1]
        return bool(t), t
    return ten


def can_xem(kho, tam):
    """{id: vật + 'goc' (tên Mapillary gọi)} của những thứ mới: chưa từng xem, hoặc từng bị loại mà nay có ảnh mới."""
    ten, (bien, tocdo), da, ra = ten_goc(kho), doc_nguon(kho), so_da_xem(kho), {}
    co = {r["ma"] for r in bien + tocdo}
    for r in dong(tam / "thay.jsonl"):
        if r["id"] in co or r["id"] in ra or da.get(r["id"]) in ("", r["last_seen_at"][:10]):
            continue
        dang, t = ten(r["object_value"])
        if dang:
            ra[r["id"]] = {**r, "goc": t}
    return ra


def ten_doc(r):
    """Tên trong kho → tên bộ nhận dạng gọi."""
    return f"tốc độ {r['gia_tri']}" if r["loai"] == "giới hạn tốc độ" else r["loai"]


def can_lai(kho, tam, maps):
    """Ảnh cũ phải đọc lại vì bộ nhận dạng đã có bản mới: mọi thứ từng bị loại, và biển app báo mà chưa ai nhìn bằng mắt ('cu': tên đang ghi)."""
    if doc_moc(kho).get("mo_hinh") == phien_ban(kho):
        return {}
    import tim_go
    ten, (bien, tocdo), da, ra = ten_goc(kho), doc_nguon(kho), so_da_xem(kho), {}
    cua_app = tim_go.loai_app(maps)
    co = {r["ma"]: r for r in bien + tocdo}
    for r in dong(tam / "thay.jsonl"):
        i = r["id"]
        if i in ra:
            continue
        if q := co.get(i):
            if cua_app(q["loai"]) and "mắt" not in q["tin"]:
                ra[i] = {**r, "goc": ten(r["object_value"])[1], "cu": ten_doc(q)}
        elif da.get(i) in ("", r["last_seen_at"][:10]):
            dang, t = ten(r["object_value"])
            if dang:
                ra[i] = {**r, "goc": t}
    return ra


def anh_net(moi, lai):
    """Những vật đáng tải ảnh gốc: vật mới và biển đang có trong kho. Vài trăm nghìn vật từng bị loại thì không, ảnh gốc nặng gấp nhiều lần."""
    return set(moi) | {i for i, v in lai.items() if "cu" in v}


def doc(kho, tam, maps):
    import cv2
    import numpy as np
    import torch
    sys.path.insert(0, str(kho))
    import doan
    cv2.setNumThreads(1)
    torch.set_num_threads(os.cpu_count() or 1)
    anh = tam / "anh"
    anh.mkdir(exist_ok=True)
    moi, lai = can_xem(kho, tam), can_lai(kho, tam, maps)
    print("mới", len(moi), "| đọc lại ảnh cũ", len(lai), flush=True)
    net = anh_net(moi, lai)
    moi |= lai
    xong = {r["id"] for r in dong(tam / "doc.jsonl")}
    vi_tri = {r["id"]: r["z"] for r in dong(tam / "khung.jsonl") if r["id"] in moi and r["id"] not in xong}
    hoi = [i for i in moi if i not in xong and i not in vi_tri]
    print("cần đọc", len(hoi) + len(vi_tri), "| còn hỏi khung", len(hoi), flush=True)
    khoa, dem, so_khung = threading.Lock(), collections.Counter(), open(tam / "khung.jsonl", "a")

    def lo(q, k=0):
        try:
            r = lay(API, ids=",".join(q), fields="id,detections{image{id,thumb_1024_url,thumb_2048_url,thumb_original_url},geometry}")
            if r.status_code == 403:
                time.sleep(60)
                return lo(q, k)
            j = r.json()
        except Exception:  # noqa: BLE001
            j = {"error": 1}
        if "error" in j:
            if k < 2:
                time.sleep(1 + 2 * k)
                return lo(q, k + 1)
            if len(q) > 1:
                lo(q[:len(q) // 2], 1)
                lo(q[len(q) // 2:], 1)
            else:
                dem["không hỏi được"] += 1
            return None
        for i, v in j.items():
            z = []
            for d in v.get("detections", {}).get("data", []):
                try:
                    b = khung(d["geometry"])
                    z.append((max(b[2] - b[0], b[3] - b[1]), d["image"], b))
                except Exception:  # noqa: BLE001 - khung lạ hoặc ảnh đã gỡ
                    continue
            z = max(z, key=lambda a: a[0]) if z else None
            with khoa:
                vi_tri[i] = z
                so_khung.write(json.dumps({"id": i, "z": z}) + "\n")
        return None

    with cf.ThreadPoolExecutor(40) as ex:
        for n, _ in enumerate(ex.map(lo, [hoi[k:k + 40] for k in range(0, len(hoi), 40)])):
            if n % 500 == 499:
                print("đã hỏi khung", (n + 1) * 40, dict(dem), flush=True)
    so_khung.flush()
    ra = open(tam / "doc.jsonl", "a", encoding="utf-8")
    theo_anh = collections.defaultdict(list)
    for i, z in vi_tri.items():
        if z is None or moi[i]["goc"] is None and (z[0] < .0095 or not .3 <= (z[2][2] - z[2][0]) / max(1e-6, z[2][3] - z[2][1]) <= 1.5):
            ra.write(json.dumps({"id": i, "ten": None}) + "\n")  # không có ảnh, quá nhỏ hoặc quá dẹt
            dem["nhỏ hoặc không ảnh"] += 1
        else:
            theo_anh[z[1]["id"]].append((i, z))
    print("ảnh cần tải", len(theo_anh), dict(dem), flush=True)
    nap = {t: doan.nap_doc(t) for t in ("ten", "camera", "kdc", "bangcamera")}

    def tai(im):
        ds = theo_anh[im]
        be, goc = min(z[0] for _, z in ds) * 1024, any(i in net and z[0] * 1024 < NHO_1024 for i, z in ds)
        for k in range(4):
            try:
                u = ds[0][1][1]
                r = lay((goc and k < 2 and u.get("thumb_original_url")) or u["thumb_2048_url" if goc or be < 30 else "thumb_1024_url"])
                a = cv2.imdecode(np.frombuffer(r.content, np.uint8), 1) if r.ok else None
                if a is not None:
                    break
            except Exception:  # noqa: BLE001
                pass
            time.sleep(1 + k)
        else:
            dem["lỗi ảnh"] += 1  # không ghi, lần sau xem lại
            return []
        cao, rong, o = *a.shape[:2], []
        for i, (_, _, b) in ds:
            x0, y0, x1, y1 = b[0] * rong, b[1] * cao, b[2] * rong, b[3] * cao
            w, h = x1 - x0, y1 - y0
            c = a[int(max(0, y0 - h * .1)):int(y1 + h * .1) + 1, int(max(0, x0 - w * .1)):int(x1 + w * .1) + 1].copy() if min(w, h) >= 7 else None
            o.append((i, im, round(w), round(h), c))
        return o

    def goi(ten, x):
        lop, ham = nap[ten]
        return [(lop[p.argmax()], float(p.max()), p) for p in ham(x)] if x else []

    def cham(b):
        for i, *_ in [z for z in b if z[4] is None]:
            ra.write(json.dumps({"id": i, "ten": None}) + "\n")
        b = [z for z in b if z[4] is not None]
        cam = [z for z in b if moi[z[0]]["goc"] == "camera"]
        bien = [z for z in b if moi[z[0]]["goc"] != "camera"]
        kq = [(z, KIEU_CAMERA.get(t), d) for z, (t, d, _) in zip(cam, goi("camera", [z[4] for z in cam]))]
        doc_ten = goi("ten", [z[4] for z in bien])
        la = [z for z, (t, _, _) in zip(bien, doc_ten) if t in ("khác", "đường cụt") or t.startswith(("biển chữ", "bảng mũi tên"))]
        them = {}
        for bo, ten in (("kdc", "khu đông dân cư"), ("bangcamera", "biển báo có camera phạt")):
            for z, (_, _, p) in zip(la, goi(bo, [z[4] for z in la])):
                if p[1] >= .6 and p[1] > them.get(z[0], ("", 0))[1]:
                    them[z[0]] = (ten, float(p[1]))
        for z, (t, d, _) in zip(bien, doc_ten):
            t, d = them.get(z[0], (t, d))
            kq.append((z, None if t == "khác" else t, d))
        for (i, im, w, h, c), t, d in kq:
            ra.write(json.dumps({"id": i, "anh": im, "ten": t, "diem": round(d, 3), "w": w, "h": h}, ensure_ascii=False) + "\n")
            if t or moi[i]["goc"]:
                cv2.imwrite(str(anh / f"{i}.jpg"), c)
        ra.flush()
        dem["đọc"] += len(b)

    nhac, gom = time.time(), []
    with cf.ThreadPoolExecutor(40) as ex:
        ds = list(theo_anh)
        for k in range(0, len(ds), 400):  # từng đợt, để ảnh không dồn đầy bộ nhớ
            for o in ex.map(tai, ds[k:k + 400]):
                gom += o
            cham(gom)
            gom = []
            if time.time() > nhac + 60:
                nhac = time.time()
                print(k, "/", len(ds), dict(dem), flush=True)
    print("XONG", dict(dem))


# --- chọn, xếp tờ, ghi ----------------------------------------------------------------------------------------------------

def de_xuat(vat, d):
    """(tên, có cần soát) từ tên Mapillary gọi và tên máy đọc; None nếu bỏ."""
    goc, doc_ra, diem = vat["goc"], d["ten"], d.get("diem", 0)
    if "anh" not in d:
        return None
    if goc == "camera":
        return (doc_ra, True) if doc_ra else None
    if goc is None:
        if not doc_ra or diem < (.6 if doc_ra in ("khu đông dân cư", "biển báo có camera phạt") else NGUONG):
            return None
        return doc_ra, not doc_ra.startswith(KHOI_SOAT)
    if goc.startswith(KHOI_SOAT):  # không ai soát nên hai bên phải cùng ý
        return (goc, False) if goc == doc_ra else None
    return (doc_ra if doc_ra and diem >= NGUONG else goc), True


def chon(kho, tam, maps):
    """[(vật, đọc, tên, cần soát)], bỏ thứ kho đã có trong 25 m và trùng nhau; ảnh to trước."""
    moi = {i: v for i, v in (can_xem(kho, tam) | can_lai(kho, tam, maps)).items() if "cu" not in v}
    bo, da = mat_bo(kho), so_da_xem(kho)
    g, ra = gan_tu_nguon(*doc_nguon(kho)), []
    for d in sorted(dong(tam / "doc.jsonl"), key=lambda d: (-max(d.get("w", 0), d.get("h", 0)), d["id"])):
        v = moi.get(d["id"])
        k = v and de_xuat(v, d)
        if not k or ((d["id"], k[0]) in bo and da.get(d["id"]) == v["last_seen_at"][:10]):  # cùng ảnh, cùng tên, mắt đã bỏ
            continue
        lon, lat = v["geometry"]["coordinates"]
        if da_co(g, k[0], lat, lon):
            continue
        g.them("camera" if k[0].startswith("camera") else k[0], lat, lon)
        ra.append((v, d, *k))
    return ra


def chon_nham(kho, tam, maps):
    """[(vật, đọc, tên máy gọi)]: biển đang có trong kho, chưa ai nhìn, mà bộ nhận dạng mới chắc chắn gọi tên khác."""
    lai, ra = {i: v for i, v in can_lai(kho, tam, maps).items() if "cu" in v}, []
    for d in dong(tam / "doc.jsonl"):
        v, t = lai.get(d["id"]), d["ten"] or "khác"
        if v and d.get("diem", 0) >= CHAC and t != v["cu"]:
            ra.append((v, d, t))
    return ra


def xep_to(tam, dau, soat, moi_to=200, o=100, cot=16):
    """soat: [(mã, tên nhóm)], cùng nhóm đứng liền nhau."""
    from PIL import Image, ImageDraw, ImageFont, ImageOps
    chu = ImageFont.truetype(str(Path(__file__).resolve().parents[4] / "android/app/src/main/res/font/sign.ttf"), 13)  # phông có dấu tiếng Việt
    hinh, truoc = [], None
    for k, (ma, t) in enumerate(soat):
        if t != truoc:
            im = Image.new("RGB", (o, o + 14), (20, 60, 110))
            ve, w, y = ImageDraw.Draw(im), "", 2
            for tu in [*t.split(), None]:
                if tu is None or ve.textlength(f"{w} {tu}", font=chu) > o - 4:
                    ve.text((2, y), w.strip(), font=chu, fill="white")
                    y += 15
                    w = ""
                w += f" {tu}"
            hinh.append(im)
            truoc = t
        im = Image.new("RGB", (o, o + 14), (25, 25, 25))
        im.paste(ImageOps.contain(ImageOps.autocontrast(Image.open(tam / "anh" / f"{ma}.jpg").convert("RGB"), 1), (o - 2, o - 2)), (0, 0))
        ImageDraw.Draw(im).text((1, o - 1), str(k), font=chu, fill="yellow")
        hinh.append(im)
    for f in tam.glob(f"{dau}-[0-9]*.png"):
        f.unlink()
    for p in range(0, len(hinh), moi_to):
        q = hinh[p:p + moi_to]
        s = Image.new("RGB", (cot * o, -(-len(q) // cot) * (o + 14)))
        for i, im in enumerate(q):
            s.paste(im, (i % cot * o, i // cot * (o + 14)))
        s.save(tam / f"{dau}-{p // moi_to:02}.png")
    return -(-len(hinh) // moi_to)


def to(kho, tam, maps):
    c = chon(kho, tam, maps)
    soat = sorted((x for x in c if x[3]), key=lambda x: (x[2], -x[1]["diem"]))
    ds = [[v["id"], t] for v, _, t, _ in soat]
    (tam / "danh-sach.json").write_text(json.dumps(ds, ensure_ascii=False), encoding="utf-8")
    print("cần soát", len(soat), "mục,", xep_to(tam, "to", ds), "tờ; nhận theo máy", len(c) - len(soat))
    print(collections.Counter(t for _, _, t, s in c if s).most_common())
    nham = sorted(chon_nham(kho, tam, maps), key=lambda x: (x[0]["cu"], x[2], -x[1]["diem"]))
    ds = [[v["id"], v["cu"], t] for v, _, t in nham]
    (tam / "danh-sach-nham.json").write_text(json.dumps(ds, ensure_ascii=False), encoding="utf-8")
    print("nghi nhận nhầm", len(ds), "mục,", xep_to(tam, "nham", [(i, f"{a} → {t}?") for i, a, t in ds]), "tờ")


def ap_soat(ds, s):
    """{id: tên hoặc None} từ danh sách đã xếp tờ và kết quả soát."""
    if s.get("da_soat") != len(ds):
        sys.exit(f"Dừng: soat.json ghi đã soát {s.get('da_soat')} mục, trong tờ có {len(ds)}.")
    ra = dict(ds)
    for k in so(s.get("bo", "")):
        ra[ds[k][0]] = None
    for t, q in s.get("doi", {}).items():
        for k in so(q):
            ra[ds[k][0]] = t
    return ra


def tra_duong(maps):
    """Hàm (lat, lon, hướng) → tên đường gần nhất trong 30 m, ưu tiên đường vuông góc với mặt biển."""
    sys.path.insert(0, str(Path(maps) / "tools"))
    from tra_cuu import decode
    db = sqlite3.connect(f"{(Path(maps) / 'app/maps.sqlite').resolve().as_uri()}?mode=ro", uri=True)
    o = collections.defaultdict(list)
    for ten, g in db.execute("SELECT s.name, g.geom FROM segment g JOIN street s ON s.id = g.street_id"):
        p = decode(g)
        for (a0, o0), (a1, o1) in zip(p, p[1:]):
            n = int(math.hypot((a1 - a0) * 111320, (o1 - o0) * 103900) / 40) + 2
            for c in {(int((a0 + (a1 - a0) * t / n) * 2000), int((o0 + (o1 - o0) * t / n) * 2000)) for t in range(n + 1)}:
                o[c].append((ten, a0, o0, a1, o1))

    def tra(a, b, huong):
        nhat, y, x = (30, ""), int(a * 2000), int(b * 2000)
        for i in (-1, 0, 1):
            for j in (-1, 0, 1):
                for ten, a0, o0, a1, o1 in o.get((y + i, x + j), ()):
                    dx, dy, px, py = (o1 - o0) * 103900, (a1 - a0) * 111320, (b - o0) * 103900, (a - a0) * 111320
                    t = max(0, min(1, (px * dx + py * dy) / (dx * dx + dy * dy or 1)))
                    d = math.hypot(px - t * dx, py - t * dy)
                    if huong is not None:
                        d += abs((math.degrees(math.atan2(dx, dy)) - huong + 90) % 180 - 90) / 6
                    nhat = min(nhat, (d, ten))
        return nhat[1]
    return tra


def ghi(kho, tam, maps):
    bien, tocdo = doc_nguon(kho)
    c = chon(kho, tam, maps)
    da_doc = {d["id"] for d in dong(tam / "doc.jsonl")}
    lai = can_lai(kho, tam, maps)
    if len(sot := lai.keys() - da_doc) > max(20, len(lai) // 100):
        sys.exit(f"Dừng: còn {len(sot)} vật cũ chưa đọc lại, chạy `doc`.")
    ds = json.loads((tam / "danh-sach.json").read_text(encoding="utf-8"))
    if {i for i, _ in ds} != {v["id"] for v, _, _, s in c if s}:
        sys.exit("Dừng: danh sách trong tờ không còn khớp với kết quả đọc, chạy lại `to` rồi soát lại.")
    soat = ap_soat(ds, json.loads((tam / "soat.json").read_text(encoding="utf-8")))
    sua_bien, sua_tocdo, xoa = ghi_nham(tam, bien, tocdo, chon_nham(kho, tam, maps))
    nhom = {}
    for (loai, n), _ in sorted(collections.Counter((r["loai"], r["nhom"]) for r in bien).items(), key=lambda z: z[1]):
        nhom[loai] = n
    g, duong, a, b = gan_tu_nguon(bien, tocdo), tra_duong(maps), [], []
    for v, d, ten, can in c:
        ten = soat[v["id"]] if can else ten
        lon, lat = v["geometry"]["coordinates"]
        if not ten or da_co(g, ten, lat, lon):  # đổi tên xong có thể trùng biển đã có
            continue
        g.them("camera" if ten.startswith("camera") else ten, lat, lon)
        h = v.get("aligned_direction")
        h = None if h is None else round(h) % 360
        r = dict(lat=round(lat, 6), lon=round(lon, 6), huong="" if h is None else h, duong=duong(lat, lon, h),
                 ngay_dau=v["first_seen_at"][:10], ngay=v["last_seen_at"][:10], ma=v["id"], anh=d["anh"])
        if ten.startswith("camera"):
            b.append(dict(r, nhom="camera", loai=ten, gia_tri="", tin="đã soát bằng mắt"))
        elif re.fullmatch(r"tốc độ \d+", ten):
            b.append(dict(r, nhom="biển", loai="giới hạn tốc độ", gia_tri=ten[7:], tin="đã soát bằng mắt"))
        elif ten in nhom:
            a.append(dict(r, nhom=nhom[ten], loai=ten, tin="mắt" if can else tin(ten), ghi_chu="", bien_phu=""))
        else:
            sys.exit(f"Dừng: kho chưa có loại {ten!r}, xem lại tên trong soat.json.")
    for f, q, cot in ((tam / "bien.csv", a + sua_bien, bien[0]), (tam / "tocdo.csv", b + sua_tocdo, tocdo[0])):
        with open(f, "w", newline="", encoding="utf-8") as t:
            w = csv.DictWriter(t, list(cot), lineterminator="\n")
            w.writeheader()
            w.writerows(q)
    (tam / "xoa.txt").write_text("".join(f"{i}\n" for i in sorted(xoa)), encoding="utf-8")
    cu = {i for i, v in lai.items() if "cu" in v} - xoa
    xem_xong = da_doc - cu  # tính một lần: trong vòng lặp thì vài trăm nghìn vật mất hàng giờ
    ghi_so(kho, {r["id"]: r["last_seen_at"][:10] for r in dong(tam / "thay.jsonl") if r["id"] in xem_xong})
    f = Path(kho) / "ban-do-giao-thong/da-quet/mat-bo.csv"
    bo = mat_bo(kho) | {(i, t) for i, t in ds if soat[i] != t} | {(i, lai[i]["cu"]) for i in xoa}
    with open(f, "w", newline="", encoding="utf-8") as t:
        csv.writer(t, lineterminator="\n").writerows(sorted(bo))
    ghi_moc(kho, mo_hinh=phien_ban(kho))
    print("nhìn lại biển đã có:", len(sua_bien) + len(sua_tocdo), "giữ hoặc đổi tên, xoá", len(xoa))
    print("thêm: biển", len(a), "tốc độ và camera", len(b), collections.Counter(r["loai"] for r in a + b).most_common())


def ghi_nham(tam, bien, tocdo, chon):
    """Biển trong kho bị máy gọi tên khác, sau khi soát -> (dòng cho bien.csv, dòng cho tocdo.csv, các mã phải xoá).
    soat-nham.json: {"da_soat", "bo": "số cần xoá", "doi": {"tên đúng": "số"}}; không nhắc tới là tên cũ đúng, giữ và ghi là mắt đã xem."""
    ds = json.loads((tam / "danh-sach-nham.json").read_text(encoding="utf-8"))
    if {i for i, _, _ in ds} != {v["id"] for v, _, _ in chon}:
        sys.exit("Dừng: danh sách nhận nhầm không còn khớp, chạy lại `to` rồi soát lại.")
    if not ds:
        return [], [], set()
    doi = ap_soat([(i, cu) for i, cu, _ in ds], json.loads((tam / "soat-nham.json").read_text(encoding="utf-8")))
    return doi_ten(bien, tocdo, doi)


def doi_ten(bien, tocdo, doi):
    """doi: {mã: tên đúng, None là không phải biển} -> (dòng cho bien.csv, dòng cho tocdo.csv, các mã phải xoá)."""
    nhom, a, b, xoa = {r["loai"]: r["nhom"] for r in bien}, [], [], set()
    g = gan_tu_nguon([r for r in bien if r["ma"] not in doi], [r for r in tocdo if r["ma"] not in doi])
    cot_bien, cot_tocdo = list(bien[0] if bien else {}), list(tocdo[0] if tocdo else {})
    for r in bien + tocdo:
        if r["ma"] not in doi:
            continue
        cu, t = ten_doc(r), doi[r["ma"]]
        if not t or (t != cu and da_co(g, t, float(r["lat"]), float(r["lon"]))):  # tên đúng đã có biển khác ở đó
            xoa.add(r["ma"])
        elif t.startswith("tốc độ "):
            b.append({**{c: r.get(c, "") for c in cot_tocdo}, "nhom": "biển", "loai": "giới hạn tốc độ", "gia_tri": t[7:], "tin": "đã soát bằng mắt"})
        elif t in nhom:
            a.append({**{c: r.get(c, "") for c in cot_bien}, "nhom": nhom[t], "loai": t, "tin": "mắt"})
        else:
            sys.exit(f"Dừng: kho chưa có loại {t!r}, xem lại tên đã soát.")
        if t != cu and cu.startswith("tốc độ ") != bool(t and t.startswith("tốc độ ")):
            xoa.add(r["ma"])  # chuyển sang file kia: xoá chỗ cũ trước khi thêm
    return a, b, xoa


def ghi_so(kho, vat):
    """vat: {mã: ngày thấy lần cuối}. Ghi sổ những thứ đã xem; lần sau chỉ xem lại khi có ảnh mới hơn hoặc bộ nhận dạng có bản mới."""
    thu = Path(kho) / "ban-do-giao-thong/da-quet"
    thu.mkdir(parents=True, exist_ok=True)
    ra = io.StringIO()
    csv.writer(ra, lineterminator="\n").writerows(sorted({**so_da_xem(kho), **vat}.items()))
    (thu / "vat.csv.gz").write_bytes(gzip.compress(ra.getvalue().encode(), 9, mtime=0))
    for f in thu.glob("*.txt.gz"):  # sổ kiểu cũ, đã gộp vào vat.csv.gz
        f.unlink()


if __name__ == "__main__":
    viec = {"quet": quet, "doc": doc, "to": to, "ghi": ghi}
    if len(sys.argv) != 5 or sys.argv[1] not in viec:
        sys.exit(__doc__)
    tam = gop.ngoai_app(sys.argv[3])
    tam.mkdir(parents=True, exist_ok=True)
    viec[sys.argv[1]](gop.ngoai_app(sys.argv[2]), tam, sys.argv[4])
