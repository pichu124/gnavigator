#!/usr/bin/env python3
"""Tìm biển, camera đã bị tháo ngoài đường: chỗ có ảnh mới chụp rõ mà không còn thấy.

    python scripts/tim_go.py nghi <kho> <tạm> <maps> [từ ngày]   sau quet_moi.py quet, cùng thư mục tạm; "từ ngày": chỉ xét ảnh chụp từ đó
    python scripts/tim_go.py to <kho> <tạm>               xếp tờ: ảnh cũ thấy biển | tối đa 3 ảnh mới nhìn về đúng chỗ đó
    python scripts/tim_go.py ghi <kho> <tạm> <maps>       thêm vào <maps>/soat/da-go.csv các số trong <tạm>/go.json

go.json: {"da_soat": số mục, "go": "3 7-9"}. Chỉ ghi "go" khi ảnh mới nhìn rõ đúng chỗ đó và biển không còn; bị che, tối,
nhìn không ra chỗ cũ thì để nguyên. Thử 32 chỗ đầu (31/12/2026): gần một nửa biển vẫn còn đó, nên đừng để máy tự bỏ.
"""
import collections
import concurrent.futures as cf
import csv
import gzip
import io
import json
import math
import sqlite3
import sys
import time
from datetime import date, datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import quet_moi as Q  # noqa: E402

VANG = 90            # ngày: ảnh mới phải sau lần cuối thấy biển ít nhất chừng này
GAN, XA = 8, 24      # mét từ chỗ chụp tới biển
LECH = 16            # độ: biển phải nằm gần giữa ảnh
CUNG_CHO = 45        # mét: có biển cùng loại thấy gần đây trong khoảng này thì biển vẫn còn
KINH, VI = 103_900, 111_320


def ngay(s):
    return date.fromisoformat(s[:10]).toordinal()


def cach(a, b):
    return math.hypot((a[0] - b[0]) * VI, (a[1] - b[1]) * KINH)


def goc(a, b):
    return abs((a - b + 180) % 360 - 180)


def o_luoi(p):
    return int(p[0] * 2000), int(p[1] * 2000)


def quanh(luoi, p):
    a, b = o_luoi(p)
    return [v for i in (-1, 0, 1) for j in (-1, 0, 1) for v in luoi.get((a + i, b + j), ())]


def dang_nghi(bien, vat):
    """bien: {ma, loai, p, cuoi}; vat: (p, ngày cuối thấy). Nghi khi quanh đó có vật được chụp lại sau này mà biển thì không."""
    luoi, cung = collections.defaultdict(list), collections.defaultdict(list)
    for p, t in vat:
        luoi[o_luoi(p)].append((p, t))
    for b in bien:
        cung[o_luoi(b["p"])].append(b)
    ra = []
    for b in bien:
        sau = b["cuoi"] + VANG
        if sum(t > sau and cach(b["p"], p) < 30 for p, t in quanh(luoi, b["p"])) < 2:
            continue
        if any(x["loai"] == b["loai"] and x["cuoi"] > sau and cach(b["p"], x["p"]) < CUNG_CHO for x in quanh(cung, b["p"])):
            continue
        ra.append(b)
    return ra


def nhin_ro(anh, p, huong):
    """Ảnh chụp ban ngày, đứng gần, biển nằm gần giữa ảnh và quay mặt về phía ảnh -> (mã, lúc chụp, chuyến, mét, lệch, toàn cảnh)."""
    x = (anh.get("computed_geometry") or anh["geometry"])["coordinates"]
    q, h = (x[1], x[0]), anh.get("computed_compass_angle", anh.get("compass_angle"))
    gio = (datetime.fromtimestamp(anh["captured_at"] / 1000, timezone.utc).hour + 7) % 24
    m = cach(p, q)
    if h is None or not GAN <= m <= XA or not 7 <= gio < 17:
        return None
    toi = math.degrees(math.atan2((p[1] - q[1]) * KINH, (p[0] - q[0]) * VI)) % 360
    if (not anh.get("is_pano") and goc(h, toi) > LECH) or (huong is not None and goc(huong, toi + 180) > 50):
        return None
    return anh["id"], anh["captured_at"], anh["sequence"], round(m), round((toi - h + 180) % 360 - 180), bool(anh.get("is_pano"))


def loai_app(maps):
    """Tên các loại app có báo: biển trong KINDS của gnavtools.goi, và camera."""
    sys.path.insert(0, str(Path(__file__).resolve().parents[4] / "tools"))
    from gnavtools.goi import KINDS
    db = sqlite3.connect(f"{(Path(maps) / 'app/maps.sqlite').resolve().as_uri()}?mode=ro", uri=True)
    ten = {v for k, v in db.execute("SELECT code, name_vi FROM kind") if k in KINDS}
    return lambda t: t in ten or t.startswith("camera ")


def nghi(kho, tam, maps, tu=None):
    cua_app = loai_app(maps)
    vat, cuoi = [], {}
    for v in Q.dong(tam / "thay.jsonl"):
        if v["id"] not in cuoi:
            x = v["geometry"]["coordinates"]
            cuoi[v["id"]] = ngay(v["last_seen_at"])
            vat.append(((x[1], x[0]), cuoi[v["id"]]))
    bien = []
    for f in ("bien-den-vach.csv.gz", "toc-do-va-camera.csv.gz"):
        for r in csv.DictReader(gzip.open(kho / "ban-do-giao-thong/nguon" / f, "rt", encoding="utf-8-sig")):
            if r["ma"] and cua_app(r["loai"]):
                bien.append({"ma": r["ma"], "loai": r["loai"], "p": (float(r["lat"]), float(r["lon"])),
                             "huong": float(r["huong"]) if (r.get("huong") or "").strip() else None, "cuoi": cuoi.get(r["ma"]) or ngay(r["ngay"])})
    ds = dang_nghi(bien, vat)
    luu = tam / "nghi.jsonl"
    da = {d["ma"] for d in Q.dong(luu)}
    ds = [b for b in ds if b["ma"] not in da]
    print(len(bien), "biển và camera,", len(ds) + len(da), "chỗ đáng nghi, còn hỏi", len(ds), flush=True)
    dem = collections.Counter()

    def hoi(b):
        (y, x), a, c = b["p"], XA / VI, XA / KINH
        bat_dau = max(b["cuoi"] + VANG, ngay(tu) if tu else 0)
        for k, nhieu in enumerate((200, 100, 50, 20, 10, 5)):  # chỗ quá nhiều ảnh thì Mapillary chỉ trả được ít
            try:
                r = Q.lay(Q.API + "images", fields="id,captured_at,computed_geometry,geometry,computed_compass_angle,compass_angle,is_pano,sequence",
                          limit=nhieu, bbox=f"{x - c:.6f},{y - a:.6f},{x + c:.6f},{y + a:.6f}",
                          start_captured_at=date.fromordinal(bat_dau).isoformat() + "T00:00:00Z")
                if r.status_code == 200:
                    return b, [z for z in (nhin_ro(i, b["p"], b["huong"]) for i in r.json()["data"]) if z]
                dem[r.status_code] += 1
                if r.status_code == 403:
                    time.sleep(60)
            except Exception as e:  # noqa: BLE001 - mạng chập chờn thì thử lại
                dem[type(e).__name__] += 1
            time.sleep(1 + k)
        return b, None

    hong, nhac = 0, time.time()
    with open(luu, "a") as f, cf.ThreadPoolExecutor(40) as ex:
        for n, xong in enumerate(cf.as_completed([ex.submit(hoi, b) for b in ds]), 1):
            b, anh = xong.result()
            if anh is None:
                hong += 1
            else:
                f.write(json.dumps({**b, "anh": anh}, ensure_ascii=False) + "\n")
            if time.time() > nhac + 60:
                nhac = time.time()
                f.flush()
                print(n, dict(dem), flush=True)
    ds = can_nhin(tam)
    print("XONG, hỏng", hong, "| cần nhìn", len(ds), collections.Counter(b["loai"] for b in ds).most_common())
    if hong:
        sys.exit("Còn chỗ chưa hỏi được: chạy lại lệnh này.")


def can_nhin(tam):
    """Có ảnh rõ từ ít nhất hai chuyến khác nhau."""
    ds = [b for b in Q.dong(tam / "nghi.jsonl") if len({a[2] for a in b["anh"]}) >= 2]
    return sorted(ds, key=lambda b: (b["loai"], b["p"]))


def to(kho, tam, moi_to=28):
    from PIL import Image, ImageDraw, ImageFont
    chu = ImageFont.truetype(str(Path(__file__).resolve().parents[4] / "android/app/src/main/res/font/sign.ttf"), 13)
    ds = can_nhin(tam)

    def mo(url):
        return Image.open(io.BytesIO(Q.lay(url).content)).convert("RGB")

    def ve(viec):
        n, b = viec
        t = Image.new("RGB", (822, 170))
        d = ImageDraw.Draw(t)
        try:
            v = Q.lay(Q.API, ids=b["ma"], fields="id,detections{image{id,thumb_1024_url},geometry}").json().get(b["ma"], {})
            if v.get("detections"):
                k, im = max(((Q.khung(z["geometry"]), z["image"]) for z in v["detections"]["data"]),
                            key=lambda z: (z[0][2] - z[0][0]) * (z[0][3] - z[0][1]))
                a = mo(im["thumb_1024_url"])
                w, h = a.size
                s = max((k[2] - k[0]) * w, (k[3] - k[1]) * h) * 3
                x, y = (k[0] + k[2]) / 2 * w, (k[1] + k[3]) / 2 * h
                t.paste(a.crop((int(x - s), int(y - s * .75), int(x + s), int(y + s * .75))).resize((200, 150)), (0, 18))
            thay = {}
            for i in sorted(b["anh"], key=lambda i: -i[1]):
                thay.setdefault(i[2], i)
            for c, i in enumerate(list(thay.values())[:3]):
                a = mo(Q.lay(Q.API + i[0], fields="thumb_1024_url").json()["thumb_1024_url"])
                w, h = a.size
                if i[5]:  # toàn cảnh: cắt 60 độ quanh hướng tới biển
                    dai = Image.new("RGB", (w * 3, h))
                    for j in range(3):
                        dai.paste(a, (j * w, 0))
                    g = w * 1.5 + i[4] / 360 * w
                    a = dai.crop((int(g - w / 12), int(h * .3), int(g + w / 12), int(h * .62)))
                a.thumbnail((204, 150))
                t.paste(a, (205 + c * 206, 18))
                d.text((207 + c * 206, 1), f"{datetime.fromtimestamp(i[1] / 1000, timezone.utc):%m/%Y} cách {i[3]} m", font=chu, fill="white")
        except Exception as e:  # noqa: BLE001 - một mục hỏng thì coi như không nhìn được
            d.text((210, 70), type(e).__name__, font=chu, fill="red")
        d.text((2, 1), f"{n} {b['loai'][:17]} {date.fromordinal(b['cuoi']):%m/%y}", font=chu, fill="yellow")
        return t

    with cf.ThreadPoolExecutor(24) as ex:
        hinh = list(ex.map(ve, enumerate(ds)))
    for s in range(0, len(hinh), moi_to):
        nhom = hinh[s:s + moi_to]
        t = Image.new("RGB", (1650, (len(nhom) + 1) // 2 * 172))
        for j, h in enumerate(nhom):
            t.paste(h, (j % 2 * 828, j // 2 * 172))
        t.save(tam / f"go-{s // moi_to:02d}.png")
    (tam / "go-ds.json").write_text(json.dumps([[b["ma"], b["loai"], b["p"], max(a[1] for a in b["anh"])] for b in ds], ensure_ascii=False), encoding="utf-8")
    print("cần nhìn", len(ds), "mục,", math.ceil(len(ds) / moi_to), "tờ")


def ghi(kho, tam, maps):
    ds = json.loads((tam / "go-ds.json").read_text(encoding="utf-8"))
    g = json.loads((tam / "go.json").read_text(encoding="utf-8"))
    if g["da_soat"] != len(ds):
        sys.exit(f"Mới nhìn {g['da_soat']} trên {len(ds)} mục.")
    luu = Path(maps) / "soat/da-go.csv"
    cu = [r for r in csv.reader(luu.read_text(encoding="utf-8").splitlines())][1:] if luu.exists() else []
    moi = [[repr(ds[n][2][0]), repr(ds[n][2][1]), ds[n][1], datetime.fromtimestamp(ds[n][3] / 1000, timezone.utc).date().isoformat()] for n in sorted(Q.so(g["go"]))]
    with luu.open("w", encoding="utf-8", newline="") as f:
        w = csv.writer(f, lineterminator="\n")
        w.writerow(["lat", "lon", "loai", "den_ngay"])
        w.writerows(sorted({tuple(r) for r in cu + moi}))
    print("đã gỡ thêm", len(moi), collections.Counter(r[2] for r in moi).most_common())


if __name__ == "__main__":
    if len(sys.argv) < 4 or sys.argv[1] not in ("nghi", "to", "ghi"):
        sys.exit(__doc__)
    {"nghi": nghi, "to": to, "ghi": ghi}[sys.argv[1]](Path(sys.argv[2]), Path(sys.argv[3]), *sys.argv[4:])
