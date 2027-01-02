"""Sau mỗi lần quét: gom những ảnh bộ nhận dạng đọc sai hoặc lưỡng lự, để người (hay Claude) nhìn rồi dạy lại.

    python hoc.py gom <kho> <tạm> [báo.tsv]   xếp tờ hoc-*.png và danh-sach-hoc.json; báo.tsv: chữ gnavigator-bao người dùng gửi
    python hoc.py ghi <kho> <tạm>             sau khi nhìn: thêm nhãn vào gói, in lệnh dạy nếu đã đủ nhãn mới

Mỗi mục trong tờ: số mục, tên đề nghị, "máy:" tên máy đọc, rồi các ô cắt từ ảnh gốc của cùng vật; ô đầu (viền xanh) là tấm sẽ đem dạy.
Nhìn hết rồi ghi <tạm>/hoc.json như soat.json: {"da_soat": <số mục>, "bo": "3 7-9", "doi": {"tên đúng": "12 15"}}.
Không nhắc tới là tên đề nghị ĐÚNG. Ô đầu mà mắt cũng không đọc ra thì bỏ. Không bao giờ lấy thẳng tên máy đọc làm nhãn mà chưa nhìn.
Tên đã xem bằng mắt ngoài các tờ của quet_moi.py (ví dụ khi xem biển tốc độ) thì ghi vào <tạm>/mat.json {"mã": "tên đúng"} trước khi `gom`.
"""
import collections
import concurrent.futures as cf
import csv
import io
import json
import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "bo-nhan-dang-bien-bao/scripts"))
import quet_moi as Q  # noqa: E402

LUONG_LU = .7   # điểm là trung bình của hai bộ, nên hai bộ cãi nhau thì điểm luôn thấp hơn mức này
NHO = 24        # điểm ảnh; nhỏ hơn thì mắt cũng khó đọc
TOI_DA = 150    # ảnh lưỡng lự mỗi lần; chỗ máy chắc chắn sai và chỗ người dùng báo thì lấy hết
DU_DAY = 50     # nhãn mới kể từ lần dạy trước
GAN_BAO_M = 60
KHONG_CAM = "không phải camera"
GIAY = {"ten": 400, "ten2": 3600, "camera": 480}
CAM = {v: k for k, v in Q.KIEU_CAMERA.items()} | {KHONG_CAM: "không phải"}


def _json(p, mac_dinh):
    return json.loads(Path(p).read_text(encoding="utf-8")) if Path(p).exists() else mac_dinh


def la_camera(ten):
    return ten in CAM


def da_nhin(tam):
    """{mã: tên đúng} của mọi thứ mắt đã xem trong lần quét này. Mục bị bỏ thì không biết là gì nên không lấy."""
    ra = {}
    for ds, soat in (("danh-sach.json", "soat.json"), ("danh-sach-nham.json", "soat-nham.json")):
        a, s = _json(tam / ds, []), _json(tam / soat, None)
        if a and s:
            ra |= Q.ap_soat([(x[0], x[1]) for x in a], s)
    return {i: t for i, t in (ra | _json(tam / "mat.json", {})).items() if t}


def quanh_bao(kho, bao):
    """{mã: tên đang ghi} của biển tốc độ và camera gần các chỗ người dùng bấm báo sai."""
    dong = [d.split("\t") for d in Path(bao).read_text(encoding="utf-8").splitlines() if d.strip()]
    if not dong or dong[0][0] != "gnavigator-bao":
        sys.exit(f"Dừng: {bao} không bắt đầu bằng gnavigator-bao.")
    cho, ra = [(float(d[2]), float(d[3])) for d in dong[1:]], {}
    for r in Q.doc_nguon(kho)[1]:
        a, b = float(r["lat"]), float(r["lon"])
        if any(math.hypot((a - y) * 111320, (b - x) * 103900) <= GAN_BAO_M for y, x in cho):
            ra[r["ma"]] = Q.ten_doc(r)
    return ra


def chon(kho, tam, bao=None):
    """[(mã, tên đề nghị, máy đọc)]: chỗ máy sai, chỗ người dùng báo, rồi chỗ lưỡng lự (biển tốc độ trước, ảnh to trước)."""
    mat, nhan = da_nhin(tam), {b: _json(Path(kho) / f"nhan/{b}.json", {}) for b in ("ten", "camera")}
    cam = {r["id"] for r in Q.dong(tam / "thay.jsonl") if r.get("object_value") == "object--cctv-camera"}
    sai, lu, co = [], [], set()
    for d in {d["id"]: d for d in Q.dong(tam / "doc.jsonl")}.values():
        i = d["id"]
        if "anh" not in d or not (tam / "anh" / f"{i}.jpg").exists():
            continue
        may = d["ten"] or (KHONG_CAM if i in cam else "khác")
        if i in mat:
            co.add(i)
            if mat[i] != may:
                sai.append((i, mat[i], may))
        elif d["diem"] < LUONG_LU and min(d["w"], d["h"]) >= NHO and i not in nhan["camera" if la_camera(may) else "ten"]:
            lu.append((not may.startswith("tốc độ"), -d["w"], i, may))
    lu = [(i, t, t) for *_, i, t in sorted(lu)[:TOI_DA]]
    da = co | {x[0] for x in lu}
    bao = [(i, t, "người dùng báo") for i, t in (quanh_bao(kho, bao) if bao else {}).items() if i not in da and (la_camera(t) or not t.startswith("camera"))]
    return sorted(sai, key=lambda x: (x[1], x[2])) + bao + lu


def anh_goc(ma, n=4):
    """Các ô cắt từ ảnh gốc, nét nhất trước."""
    from PIL import Image
    for _ in range(4):
        try:
            j = Q.lay(Q.API + ma, fields="id,detections{image{id,thumb_original_url},geometry}").json()
        except Exception:  # noqa: BLE001
            continue
        if "error" not in j:
            break
    else:
        return []
    z, ra = [], []
    for d in j.get("detections", {}).get("data", []):
        try:
            k = Q.khung(d["geometry"])
            z.append((max(k[2] - k[0], k[3] - k[1]), d["image"]["thumb_original_url"], k))
        except Exception:  # noqa: BLE001 - khung lạ hoặc ảnh đã gỡ
            continue
    for _, url, (x0, y0, x1, y1) in sorted(z, key=lambda a: -a[0])[:n]:
        try:
            a = Image.open(io.BytesIO(Q.lay(url).content)).convert("RGB")
        except Exception:  # noqa: BLE001
            continue
        w, h, dx, dy = *a.size, (x1 - x0) * .1, (y1 - y0) * .1
        ra.append(a.crop((int(max(0, x0 - dx) * w), int(max(0, y0 - dy) * h), int(min(1, x1 + dx) * w) + 1, int(min(1, y1 + dy) * h) + 1)))
    return ra


def gom(kho, tam, bao=None):
    from PIL import Image, ImageDraw, ImageFont, ImageOps
    ds, thu = chon(kho, tam, bao), tam / "hoc-anh"
    thu.mkdir(exist_ok=True)
    chu = ImageFont.truetype(str(Path(__file__).resolve().parents[4] / "android/app/src/main/res/font/sign.ttf"), 13)

    def mot(x):
        goc = anh_goc(x[0], 5)
        if not goc:
            return None
        goc[0].save(thu / f"{x[0]}.jpg", quality=95)
        return x, goc

    with cf.ThreadPoolExecutor(16) as ex:
        co = [k for k in ex.map(mot, ds) if k]
    for f in tam.glob("hoc-[0-9]*.png"):
        f.unlink()
    o, cot, moi_to = 124, 3, 42
    rong = 110 + 5 * o
    for p in range(0, len(co), moi_to):
        q = co[p:p + moi_to]
        s = Image.new("RGB", (cot * rong, -(-len(q) // cot) * o), "white")
        ve = ImageDraw.Draw(s)
        for k, ((_, ten, may), anh) in enumerate(q):
            x, y, t, d = k % cot * rong, k // cot * o, [f"#{p + k}"], ""
            for tu in [*ten.split(), None, "máy:", *may.split(), None]:
                if tu is None or ve.textlength(f"{d} {tu}", font=chu) > 104:
                    t.append(d.strip())
                    d = ""
                d += f" {tu}" if tu else ""
            ve.text((x + 2, y + 2), "\n".join(t[:8]), font=chu, fill="black")
            for c, a in enumerate(anh[:5]):
                s.paste(ImageOps.contain(ImageOps.autocontrast(a, 1), (o - 6, o - 6), Image.BICUBIC), (x + 110 + c * o, y + 3))
            ve.rectangle((x + 108, y + 1, x + 108 + o - 4, y + o - 3), outline=(0, 120, 255), width=2)
        s.save(tam / f"hoc-{p // moi_to:02}.png")
    (tam / "danh-sach-hoc.json").write_text(json.dumps([x for x, _ in co], ensure_ascii=False), encoding="utf-8")
    print("cần nhìn", len(co), "mục,", -(-len(co) // moi_to), "tờ; không lấy được ảnh", len(ds) - len(co))
    print(collections.Counter("máy sai" if a != b and b != "người dùng báo" else "người dùng báo" if a != b else "lưỡng lự" for (_, a, b), _ in co))


def nhan_moi(kho, tam):
    """{bộ: {mã: nhãn}} từ hoc.json; dừng khi chưa nhìn hết hoặc gõ sai tên."""
    ds = _json(tam / "danh-sach-hoc.json", [])
    kq, ra = Q.ap_soat([(i, t) for i, t, _ in ds], _json(tam / "hoc.json", {})) if ds else {}, {"ten": {}, "camera": {}}
    ten = set(_json(Path(kho) / "nhan/ten.json", {}).values()) | {"khác"}
    for i, t in kq.items():
        if t is None:
            continue
        if la_camera(t):
            ra["camera"][i] = CAM[t]
        elif t in ten:
            ra["ten"][i] = t
        else:
            sys.exit(f"Dừng: bộ nhận dạng chưa có tên {t!r}. Gõ sai thì sửa hoc.json; đúng là loại mới thì thêm bằng bo.py nhan.")
    return ra


def sua_kho(kho, tam, nhan):
    """Thứ kho đang ghi khác nhãn mắt vừa xem -> hoc-bien.csv, hoc-tocdo.csv, hoc-xoa.txt cho them.py; trả số chỗ khác."""
    bien, tocdo = Q.doc_nguon(kho)
    loai = {r["loai"] for r in bien}
    dang = {r["ma"]: Q.ten_doc(r) for r in bien + tocdo}
    dung = {i: None if t == "khác" else t for i, t in nhan["ten"].items()} | {i: None for i, t in nhan["camera"].items() if t == "không phải"}
    doi = {i: t for i, t in dung.items() if i in dang and dang[i] != t and (t is None or t in loai or t.startswith("tốc độ "))}
    a, b, xoa = Q.doi_ten(bien, tocdo, doi)
    for f, q, cot in (("hoc-bien.csv", a, bien), ("hoc-tocdo.csv", b, tocdo)):
        with open(tam / f, "w", newline="", encoding="utf-8") as t:
            w = csv.DictWriter(t, list(cot[0]) if cot else [], lineterminator="\n")
            w.writeheader()
            w.writerows(q)
    (tam / "hoc-xoa.txt").write_text("".join(f"{i}\n" for i in sorted(xoa)), encoding="utf-8")
    bo = Q.mat_bo(kho) | {(i, dang[i]) for i in xoa}
    if xoa:
        with open(Path(kho) / "ban-do-giao-thong/da-quet/mat-bo.csv", "w", newline="", encoding="utf-8") as t:
            csv.writer(t, lineterminator="\n").writerows(sorted(bo))
    for i, t in doi.items():
        print("kho ghi sai:", i, dang[i], "->", t)
    return len(doi)


def can_day(kho):
    """Các bộ đã dồn đủ nhãn mới kể từ lần dạy trước."""
    cl = _json(Path(kho) / "chat-luong.json", {})
    return [b for b in GIAY if cl.get(b, {}).get("nhan_doi_sau_do", 0) >= DU_DAY]


def ghi(kho, tam):
    import bo
    nhan = nhan_moi(kho, tam)
    if sua_kho(kho, tam, nhan):
        print("Sửa kho: them.py --xoa hoc-xoa.txt trước, rồi them.py hoc-bien.csv, hoc-tocdo.csv")
    for b, sua in nhan.items():
        if sua:
            print(b, bo.sua_nhan(Path(kho), b, sua, tam / "hoc-anh"))
    cl = _json(Path(kho) / "chat-luong.json", {})
    print("nhãn mới kể từ lần dạy trước:", {b: cl.get(b, {}).get("nhan_doi_sau_do", 0) for b in GIAY})
    for b in can_day(kho):
        print(f"ĐỦ ĐỂ DẠY: python ../bo-nhan-dang-bien-bao/scripts/bo.py day {kho} {b} {GIAY[b]} --khong-kem")
    if not can_day(kho):
        print(f"Chưa đủ {DU_DAY} nhãn mới, chưa dạy. Vẫn phải lưu nhãn: bo.py goi, rồi đẩy repo riêng tư.")


if __name__ == "__main__":
    if len(sys.argv) not in (4, 5) or sys.argv[1] not in ("gom", "ghi") or (sys.argv[1] == "ghi" and len(sys.argv) == 5):
        sys.exit(__doc__)
    K, T = Q.gop.ngoai_app(sys.argv[2]), Q.gop.ngoai_app(sys.argv[3])
    gom(K, T, *sys.argv[4:]) if sys.argv[1] == "gom" else ghi(K, T)
