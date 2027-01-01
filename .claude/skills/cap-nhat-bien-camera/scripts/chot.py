#!/usr/bin/env python3
"""Chốt một lần cập nhật: đủ cả phần tìm biển mới lẫn phần dò lại biển cũ thì mới dựng gói cho app.

    python scripts/chot.py <kho> <tạm> <maps> <roads.bin>

<kho>: bản clone traffic-sign-detector; <maps>: bản clone maps-collector; <tạm>: thư mục của lần quét này; roads.bin: ở Release dev.
Thiếu bước nào thì in ra bước đó, không ghi gì. Đủ thì ghi <kho>/ban-do-giao-thong/goi-app/bien-bao.gnav
và thêm một dòng vào <kho>/ban-do-giao-thong/da-quet/nhat-ky.csv.
"""
import collections
import csv
import sqlite3
import struct
import sys
import tempfile
import time
from datetime import date
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import quet_moi as Q  # noqa: E402
import tim_go as T  # noqa: E402

GOI = "ban-do-giao-thong/goi-app/bien-bao.gnav"
NHAT_KY = "ban-do-giao-thong/da-quet/nhat-ky.csv"
CU_NHAT = 7 * 86400  # giây: lần quét cũ hơn thì không gọi là quét lần này
HONG_CU = .02        # phần chỗ cũ được phép không hỏi được, vì Mapillary hay báo lỗi ở vài chỗ quá nhiều ảnh
HONG_MOI = 20        # số vật mới được phép không tải được ảnh; không vào sổ nên lần sau tự xem lại
COT = ["ngay", "cu_da_do", "cu_dang_nghi", "khong_hoi_duoc", "bien_moi", "go_tong", "goi_bien", "goi_camera", "truoc_gop"]


def dem_goi(b):
    """(số biển, số camera) trong gói."""
    i = 8 + struct.unpack(">H", b[6:8])[0]
    n = struct.unpack(">I", b[i:i + 4])[0]
    i += 4 + n * 13
    return n, struct.unpack(">I", b[i:i + 4])[0]


def thieu_moi(kho, tam, maps):
    """Phần tìm biển mới: mọi ô đã quét, mọi thứ thấy được đã đọc, soát, vào sổ, vào kho của app."""
    loi, xong = [], tam / "xong.jsonl"
    if not xong.exists() or time.time() - xong.stat().st_mtime > CU_NHAT:
        return ["biển mới: chưa quét, hoặc lần quét đã quá 7 ngày -> quet_moi.py quet, thư mục tạm mới"], 0
    db = sqlite3.connect(f"{(maps / 'app/maps.sqlite').resolve().as_uri()}?mode=ro", uri=True)
    o = {divmod(c, 100000) for c, in db.execute("SELECT cell FROM point UNION SELECT cell FROM camera")}
    con = o - {tuple(x) for x in Q.dong(xong)}
    if con:
        loi.append(f"biển mới: còn {len(con)} trên {len(o)} ô chưa quét xong -> quet_moi.py quet")
    chua = len(Q.can_xem(kho, tam))
    if chua > HONG_MOI:
        loi.append(f"biển mới: còn {chua} vật chưa đọc hoặc chưa soát -> quet_moi.py doc, to, nhìn các tờ, ghi")
    if Q.doc_moc(kho).get("mo_hinh") != Q.phien_ban(kho):
        loi.append(f"ảnh cũ: bộ nhận dạng có bản mới {Q.phien_ban(kho)}, chưa đọc lại ảnh cũ -> quet_moi.py doc, to, nhìn các tờ, ghi")
    if not (tam / "bien.csv").exists() or not (tam / "tocdo.csv").exists():
        return loi + ["biển mới: chưa ghi kết quả soát -> quet_moi.py ghi"], 0
    moi = [r for f in ("bien.csv", "tocdo.csv") for r in csv.DictReader((tam / f).read_text(encoding="utf-8").splitlines())]
    dem = collections.Counter(r["ma"] for q in Q.doc_nguon(kho) for r in q)
    co = set(dem)
    if sot := [r["ma"] for r in moi if r["ma"] not in co]:
        loi.append(f"biển mới: {len(sot)} điểm chưa vào kho -> them.py cho bien.csv và tocdo.csv")
    xoa = (tam / "xoa.txt").read_text(encoding="utf-8").split() if (tam / "xoa.txt").exists() else []
    if con := {i for i in xoa if dem[i] > (i in {r["ma"] for r in moi})}:  # đổi sang file kia thì còn đúng một dòng
        loi.append(f"ảnh cũ: còn {len(con)} biển nhận nhầm chưa xoá khỏi kho -> them.py --xoa")
    lac = 0
    for r in moi:
        p = float(r["lat"]), float(r["lon"])
        cam = r["loai"].startswith("camera ")
        hoi = "SELECT lat, lon FROM camera WHERE abs(lat - ?) < .001 AND abs(lon - ?) < .001" if cam else \
            "SELECT lat, lon FROM point_full WHERE abs(lat - ?) < .001 AND abs(lon - ?) < .001 AND name_vi = ?"
        lac += not any(T.cach(p, x) < 60 for x in db.execute(hoi, p if cam else (*p, r["loai"])))
    if lac:
        loi.append(f"biển mới: {lac} điểm chưa có trong maps-collector -> dựng lại bản đồ rồi build.py")
    return loi, len(moi)


def thieu_cu(kho, tam, maps):
    """Phần dò biển cũ: mọi biển, camera app báo đều đã xét; chỗ đáng nghi đều đã hỏi ảnh, lọc và nhìn bằng mắt."""
    bien, vat = T.bien_app(kho, tam, maps)
    nghi = {b["ma"] for b in T.dang_nghi(bien, vat)}
    sot = len(nghi - {d["ma"] for d in Q.dong(tam / "nghi.jsonl")})
    so = {"cu_da_do": len(bien), "cu_dang_nghi": len(nghi), "khong_hoi_duoc": sot}
    if sot > HONG_CU * len(nghi):
        return [f"biển cũ: còn {sot} trên {len(nghi)} chỗ đáng nghi chưa hỏi ảnh mới -> tim_go.py nghi"], so
    if chua := {b["ma"] for b in T.hai_chuyen(kho, tam)} - {d["ma"] for d in Q.dong(tam / "loc.jsonl")}:
        return [f"biển cũ: còn {len(chua)} chỗ chưa lọc -> tim_go.py loc"], so
    if n := len(T.can_nhin(kho, tam)):
        return [f"biển cũ: còn {n} chỗ chưa nhìn bằng mắt -> tim_go.py to, nhìn các tờ, ghi"], so
    return [], so


def so_dong(f):
    return max(0, len(f.read_text(encoding="utf-8").splitlines()) - 1) if f.exists() else 0


def dung_goi(maps, duong):
    """(gói, số biển tốc độ chưa xem ảnh, số điểm trước khi gộp các điểm trùng)"""
    from gnavtools import goi  # đường dẫn do T.loai_app thêm
    with tempfile.TemporaryDirectory() as d:
        ra, can = Path(d) / "goi.gnav", Path(d) / "can.csv"
        goc = goi.main([str(maps / "app/maps.sqlite"), "--out", str(ra), "--duong", str(duong), "--can-soat", str(can)])
        return ra.read_bytes(), so_dong(can), goc


def chot(kho, tam, maps, duong):
    loi, moi = thieu_moi(kho, tam, maps)
    if not (tam / "thay.jsonl").exists():
        return loi
    loi_cu, so = thieu_cu(kho, tam, maps)
    if loi := loi + loi_cu:
        return loi
    goi, can, goc = dung_goi(maps, duong)
    if can:
        return [f"giới hạn tốc độ: còn {can} biển chưa xem ảnh -> goi.py --can-soat, ghi vào soat/toc-do.csv"]
    dich, go = kho / GOI, so_dong(maps / "soat/da-go.csv")
    bien, cam = dem_goi(goi)
    if dich.exists():
        nhat_ky = kho / NHAT_KY
        truoc = list(csv.DictReader(nhat_ky.read_text(encoding="utf-8").splitlines()))[-1] if nhat_ky.exists() else {}
        go_cu = int(truoc.get("go_tong") or 0)
        cu = int(truoc.get("truoc_gop") or 0) or sum(dem_goi(dich.read_bytes()))  # gói trước 01/01/2027 chưa gộp
        if (hut := cu - goc) > go - go_cu + cu // 100:
            return [f"gói ít đi {hut} điểm mà chỉ gỡ thêm {go - go_cu} -> tìm nguyên nhân, đừng đẩy"]
    dich.parent.mkdir(parents=True, exist_ok=True)
    dich.write_bytes(goi)
    dong = {"ngay": date.today().isoformat(), **so, "bien_moi": moi, "go_tong": go, "goi_bien": bien, "goi_camera": cam, "truoc_gop": goc}
    f = kho / NHAT_KY
    f.parent.mkdir(parents=True, exist_ok=True)
    cac_dong = list(csv.DictReader(f.read_text(encoding="utf-8").splitlines())) if f.exists() else []
    with f.open("w", encoding="utf-8", newline="") as t:
        w = csv.DictWriter(t, COT, lineterminator="\n")
        w.writeheader()
        w.writerows([*cac_dong, dong])
    T.ghi_so(kho, tam)
    Q.ghi_moc(kho, ngay=dong["ngay"])
    print("ĐỦ. Đã ghi gói:", dong)
    return []


if __name__ == "__main__":
    if len(sys.argv) != 5:
        sys.exit(__doc__)
    if thieu := chot(*(Q.gop.ngoai_app(p) for p in sys.argv[1:5])):
        sys.exit("CHƯA ĐỦ, chưa ghi gói:\n- " + "\n- ".join(thieu))
