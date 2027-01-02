"""Sửa nhãn, dạy lại, xem lại và đóng gói các bộ nhận dạng biển báo, camera.

    python bo.py xem  <gói>                          trong gói có gì, phiên bản nào
    python bo.py to   <gói> <bộ> <ra.png>            ảnh mẫu, mỗi nhãn một hàng, để thấy nhãn đặt sai hàng loạt
    python bo.py soat <gói> <bộ> <ra.png> [--ma a,b] ảnh có mã mà máy gọi khác nhãn, hoặc đúng những mã đã cho
    python bo.py nhan <gói> <bộ> <sửa.json> [--anh <thư mục>]   {"mã": "nhãn mới" hoặc null để bỏ}
    python bo.py day  <gói> <bộ> <giây> [--thay | --khong-kem]   dạy, đo trên ảnh để riêng, chỉ thay khi không kém bộ cũ
    python bo.py goi  <gói> [<thư mục ra>] --ghi-chu "đã đổi gì"   ghi phiên bản mới; có thư mục ra thì đóng thêm file zip

<gói> là thư mục đã giải nén, có mo-hinh/, nhan/, anh-hoc/.
"""
import argparse
import collections
import datetime
import hashlib
import json
import random
import shutil
import sys
import time
import zipfile
from pathlib import Path

import cv2
import numpy as np
import torch

import doan

TEN_GOI = "bo-nhan-dang-bien-bao"
KEM = .01  # bộ mới được kém bộ cũ tối đa từng này mà vẫn thay; dạy đều đặn thì dùng --khong-kem, kẻo mỗi lần tụt một chút
DU_LUOT = 500  # ít lượt hơn thì bộ mới thường kém chỉ vì chưa học xong


def doc(p, mac_dinh=None):
    return json.loads(Path(p).read_text(encoding="utf-8")) if Path(p).exists() else mac_dinh


def ghi(p, d):
    Path(p).write_text(json.dumps(d, ensure_ascii=False, indent=0), encoding="utf-8")


def ngoai_repo(p):
    """Mô hình và ảnh học từ Mapillary không được nằm trong repo công khai chứa skill này."""
    p = Path(p).resolve()
    for cha in (p, *p.parents):
        if (cha / ".claude/skills" / TEN_GOI).exists():
            sys.exit(f"Dừng: {p} nằm trong repo công khai {cha}. Để gói ở thư mục khác, ngoài repo.")
    return p


def de_rieng(ma):
    """Khoảng 12% ảnh không bao giờ được dạy, chọn theo mã nên lần nào cũng là những ảnh đó."""
    return int(hashlib.md5(ma.encode()).hexdigest(), 16) % 100 < 12


def nguon(bo):
    """Bộ giữ nhãn và ảnh: `ten2` dùng chung của `ten`."""
    return doan.BO[bo].nguon or bo


def ten_nhan(bo, v):
    """Giá trị trong file nhãn đổi ra tên lớp; None nếu nhãn không dùng để dạy (ví dụ "không rõ")."""
    b = doan.BO[bo]
    if v == "không rõ" and v not in (b.nhan or ()):
        return None
    if b.nhan:
        return b.lop[b.nhan.index(v)] if v in b.nhan else None
    return v if b.lop is None or v in b.lop else None


def mau(goi, bo):
    """(mã, tên lớp, ảnh đã chuẩn bị) của mọi nhãn có ảnh."""
    ra = []
    for ma, v in sorted(doc(goi / f"nhan/{nguon(bo)}.json", {}).items()):
        t = ten_nhan(bo, v)
        p = goi / f"anh-hoc/{nguon(bo)}/{ma}.jpg"
        a = cv2.imread(str(p)) if t and p.exists() else None
        if a is not None and min(a.shape[:2]) > 3:
            ra.append((ma, t, doan.chuan_bi(bo, a)))
    return ra


def bien_dang(a, rng, guong):
    h, w = a.shape[:2]
    goc = np.float32([[0, 0], [w, 0], [w, h], [0, h]])
    lech = goc + np.float32(rng.uniform(-.11, .11, (4, 2)) * [w, h])
    a = cv2.warpPerspective(a, cv2.getPerspectiveTransform(goc, lech), (w, h), borderMode=cv2.BORDER_REPLICATE)
    if rng.random() < .5:  # ảnh nhỏ, mờ như chụp từ xa
        f = rng.uniform(.25, .6)
        a = cv2.resize(cv2.resize(a, (max(6, int(w * f)), max(6, int(h * f))), interpolation=cv2.INTER_AREA), (w, h), interpolation=cv2.INTER_CUBIC)
    if guong and rng.random() < .5:
        a = a[:, ::-1]
    a = a.astype(np.float32) * rng.uniform(.5, 1.4) + rng.uniform(-25, 25) + rng.normal(0, rng.uniform(0, 7), a.shape) + rng.uniform(-12, 12, 3)
    return np.clip(a, 0, 255)


def do_dung(bo, lop, mang, thu, chung):
    """Tỉ lệ gọi đúng tên trên các ảnh thử có tên nằm trong `chung`."""
    chon = [m for m in thu if m[1] in chung]
    if not chon:
        return 0.
    p = doan.cham(bo, mang, [a for _, _, a in chon]).argmax(1)
    return float(np.mean([lop[q] == t for q, (_, t, _) in zip(p, chon)]))


def day(goi, bo, giay, thay=False, kem=KEM):
    goi = ngoai_repo(goi)
    torch.manual_seed(1)
    rng = np.random.default_rng(1)
    A = mau(goi, bo)
    hoc, thu = [m for m in A if not de_rieng(m[0])], [m for m in A if de_rieng(m[0])]
    dem = collections.Counter(t for _, t, _ in hoc)
    lop = doan.BO[bo].lop
    if lop is None:
        it = sorted(t for t, k in dem.items() if k < 12)
        if it:
            print("Bỏ các tên dưới 12 ảnh:", ", ".join(it))
        lop = (["khác"] if "khác" in dem else []) + sorted(t for t, k in dem.items() if k >= 12 and t != "khác")
        hoc = [m for m in hoc if m[1] in lop]
    thieu = [t for t in lop if not dem[t]]
    if thieu:
        sys.exit(f"Bộ {bo}: không có ảnh nào cho {thieu}")
    theo = [[a for _, t, a in hoc if t == u] for u in lop]
    cl = doc(goi / "chat-luong.json", {})
    co_cu, sach_cu = (goi / f"mo-hinh/{bo}.pt").exists(), bool(cl.get(bo, {}).get("sach"))
    hoc_tiep = co_cu and doan.BO[bo].hoc_tiep
    mang = doan.BO[bo].tao(len(lop))
    if hoc_tiep:
        lop_cu, cu = doan.nap(bo, goi / "mo-hinh")
        if lop_cu == lop:
            mang = cu
        else:  # thêm, bớt loại: giữ nguyên phần thân, chép hàng của từng loại đã biết trong lớp cuối
            moi, cu = mang.state_dict(), cu.state_dict()
            for k in moi:
                if moi[k].shape == cu[k].shape and not k.startswith("dau."):
                    moi[k].copy_(cu[k])
                else:
                    for i, t in enumerate(lop):
                        if t in lop_cu:
                            moi[k][i] = cu[k][lop_cu.index(t)]
    toc_do, n = doan.BO[bo].toc_do if hoc_tiep else 2.5e-3, doan.BO[bo].lo
    toi_uu = torch.optim.AdamW(mang.parameters(), toc_do, weight_decay=.03)
    bat_dau, luot = time.time(), 0
    while (qua := time.time() - bat_dau) < giay:
        for g in toi_uu.param_groups:
            g["lr"] = toc_do * max(.02, 1 - qua / giay)
        chon = rng.integers(0, len(lop), n)
        if lop[0] == "khác":  # một phần tư lô là thứ không phải biển, để máy biết từ chối
            chon[:n // 4] = 0
        chon = chon.tolist()
        lo = [bien_dang(theo[k][rng.integers(len(theo[k]))], rng, doan.BO[bo].guong) for k in chon]
        mang.train()
        loi = torch.nn.functional.cross_entropy(mang(doan.thanh_so(bo, lo)), torch.tensor(chon), label_smoothing=.03)
        toi_uu.zero_grad()
        loi.backward()
        toi_uu.step()
        luot += 1
    # Bộ cũ chỉ được chấm trên ảnh để riêng khi chính công cụ này đã dạy nó. Bộ dạy bằng cách khác có thể đã học
    # những ảnh đó, điểm sẽ cao giả tạo; khi ấy lấy điểm đã ghi trong chat-luong.json, không có thì thôi.
    dung_cu, chung = cl.get(bo, {}).get("dung"), set(lop)
    if co_cu and sach_cu:
        cu = doan.nap(bo, goi / "mo-hinh")
        chung &= set(cu[0])
        dung_cu = do_dung(bo, *cu, thu, chung)
    kq = {"anh": len(A), "de_rieng": len(thu), "lop": len(lop), "luot": luot, "dung_moi": do_dung(bo, lop, mang, thu, chung), "dung_cu": dung_cu}
    kq["dung"] = do_dung(bo, lop, mang, thu, set(lop))
    kq["thieu_luot"] = luot < DU_LUOT
    kq["thay"] = thay or not co_cu or (dung_cu is not None and kq["dung_moi"] >= dung_cu - kem)
    if kq["thay"]:
        torch.save({k: v.half() if doan.BO[bo].mau_goc else v for k, v in mang.state_dict().items()}, goi / f"mo-hinh/{bo}.pt")
        if doan.BO[bo].lop is None:
            ghi(goi / f"mo-hinh/{bo}-lop.json", lop)
        cl[bo] = {"dung": round(kq["dung"], 3), "do_tren": len(thu), "anh": len(A), "lop": len(lop), "ngay": str(datetime.date.today()), "sach": sach_cu or not hoc_tiep}
        ghi(goi / "chat-luong.json", cl)
    return kq


def sua_nhan(goi, bo, sua, anh=None):
    goi = ngoai_repo(goi)
    if nguon(bo) != bo:
        sys.exit(f"Dừng: {bo} dùng chung nhãn, sửa ở bộ {nguon(bo)}.")
    nhan, dem = doc(goi / f"nhan/{bo}.json", {}), collections.Counter()
    kho = goi / f"anh-hoc/{bo}"
    thieu = [m for m, v in sua.items() if v is not None and not (kho / f"{m}.jpg").exists() and not (anh and (Path(anh) / f"{m}.jpg").exists())]
    if thieu:
        sys.exit(f"Dừng, thiếu ảnh của {len(thieu)} mã, ví dụ {thieu[:3]}. Đưa thư mục ảnh vào bằng --anh.")
    duoc = doan.BO[bo].nhan or doan.BO[bo].lop
    la = sorted({str(v) for v in sua.values() if v is not None and ten_nhan(bo, v) is None and v != "không rõ"})
    if la:
        sys.exit(f"Dừng, bộ {bo} không có nhãn {la}. Dùng được: {[*duoc, 'không rõ']}")
    for m, v in sua.items():
        if v is None:
            dem["bỏ" if m in nhan else "không thấy mã"] += 1
            nhan.pop(m, None)
            continue
        if not (kho / f"{m}.jpg").exists():
            a = cv2.imread(str(Path(anh) / f"{m}.jpg"))
            f = (170 if bo == "bangcamera" else 90) / max(a.shape[:2])
            a = cv2.resize(a, None, fx=f, fy=f, interpolation=cv2.INTER_AREA) if f < 1 else a
            kho.mkdir(parents=True, exist_ok=True)
            cv2.imwrite(str(kho / f"{m}.jpg"), a, [cv2.IMWRITE_JPEG_QUALITY, 86])
        if nhan.get(m) != v:
            dem["đổi" if m in nhan else "thêm"] += 1
            nhan[m] = v
    ghi(goi / f"nhan/{bo}.json", nhan)
    cl = doc(goi / "chat-luong.json", {})
    for bo in [b for b in cl if nguon(b) == bo]:
        cl[bo]["nhan_doi_sau_do"] = cl[bo].get("nhan_doi_sau_do", 0) + dem["thêm"] + dem["đổi"] + dem["bỏ"]
    ghi(goi / "chat-luong.json", cl)
    return {k: dem[k] for k in ("thêm", "đổi", "bỏ", "không thấy mã")}


def to_anh(goi, bo, ra, moi_hang=14, hang_moi_trang=16):
    """Mỗi nhãn một hàng ảnh lấy ngẫu nhiên; trả ({số hàng: nhãn}, các file ảnh)."""
    goi, ra, theo, bo = Path(goi), ngoai_repo(ra), collections.defaultdict(list), nguon(bo)
    for m, v in doc(goi / f"nhan/{bo}.json", {}).items():
        if (goi / f"anh-hoc/{bo}/{m}.jpg").exists():
            theo[str(v)].append(m)
    hang, dai = {}, []
    for k, t in enumerate(sorted(theo)):
        hang[k] = t
        d = np.full((84, 40 + 84 * moi_hang, 3), 25, np.uint8)
        cv2.putText(d, str(k), (4, 48), cv2.FONT_HERSHEY_SIMPLEX, .6, (255, 255, 255), 1)
        for c, m in enumerate(random.sample(theo[t], min(moi_hang, len(theo[t])))):
            a = cv2.imread(str(goi / f"anh-hoc/{bo}/{m}.jpg"))
            f = 80 / max(a.shape[:2])
            a = cv2.resize(a, (max(1, int(a.shape[1] * f)), max(1, int(a.shape[0] * f))))
            d[2:2 + a.shape[0], 40 + c * 84:40 + c * 84 + a.shape[1]] = a
        dai.append(d)
    return hang, ghi_trang(ra, dai, hang_moi_trang)


def ghi_trang(ra, dai, hang_moi_trang):
    trang = []
    for k in range(0, len(dai), hang_moi_trang):
        trang.append(ra.with_name(f"{ra.stem}-{len(trang) + 1:02d}{ra.suffix}"))
        cv2.imwrite(str(trang[-1]), np.vstack(dai[k:k + hang_moi_trang]))
    return trang


def soat(goi, bo, ra, chon=None, toi_da=160):
    """Ảnh máy gọi khác nhãn, chắc nhất trước (hoặc các mã trong `chon`): ([(mã, nhãn, máy gọi, độ chắc)], các file ảnh)."""
    goi, ra = Path(goi), ngoai_repo(ra)
    bo = nguon(bo)
    lop, ham = doan.nap_doc(bo, goi / "mo-hinh")
    A = [m for m in mau(goi, bo) if not chon or m[0] in chon]
    if not A:
        return [], []
    p = ham([cv2.imread(str(goi / f"anh-hoc/{bo}/{m[0]}.jpg")) for m in A])
    ds = [(ma, t, lop[q.argmax()], round(float(q.max()), 2)) for (ma, t, _), q in zip(A, p)]
    if not chon:
        ds = sorted((d for d in ds if d[1] != d[2] and d[1] in lop), key=lambda d: -d[3])
    o_anh = []
    for k, (ma, *_) in enumerate(ds[:toi_da]):
        o = np.full((150, 160, 3), 25, np.uint8)
        a = cv2.imread(str(goi / f"anh-hoc/{bo}/{ma}.jpg"))
        f = min(156 / a.shape[1], 128 / a.shape[0])
        a = cv2.resize(a, (max(1, int(a.shape[1] * f)), max(1, int(a.shape[0] * f))))
        o[:a.shape[0], :a.shape[1]] = a
        cv2.putText(o, ma, (2, 145), cv2.FONT_HERSHEY_SIMPLEX, .42, (255, 255, 255), 1)
        o_anh.append(o)
    while len(o_anh) % 8:
        o_anh.append(np.full((150, 160, 3), 25, np.uint8))
    return ds, ghi_trang(ra, [np.hstack(o_anh[k:k + 8]) for k in range(0, len(o_anh), 8)], 8)


def van_tay(goi):
    """Đổi khi có mô hình đổi; chỉ sửa nhãn thì giữ nguyên, để lần quét biển biết có phải đọc lại ảnh cũ không."""
    h = hashlib.sha256()
    for f in sorted((Path(goi) / "mo-hinh").glob("*")):
        h.update(f.name.encode() + b"\0" + hashlib.sha256(f.read_bytes()).digest())
    return h.hexdigest()[:16]


def dong_goi(goi, ra, ghi_chu, ngay=None):
    """Ghi phiên bản mới và mã chạy vào gói. `ra` là thư mục để đóng thêm file zip, None nếu không cần."""
    goi, ra = ngoai_repo(goi), ra and ngoai_repo(ra)
    co = [b for b in doan.BO if (goi / f"nhan/{nguon(b)}.json").exists() and (nguon(b) == b or (goi / f"mo-hinh/{b}.pt").exists())]
    for b in co:  # mọi bộ phải nạp được và chấm được một tấm trước khi đóng
        try:
            lop, mang = doan.nap(b, goi / "mo-hinh")
            doan.cham(b, mang, [np.zeros((*doan.BO[b].co[::-1], 3), np.uint8)])
        except Exception as e:
            sys.exit(f"Không đóng gói: bộ {b} hỏng ({type(e).__name__})")
    cl, nk = doc(goi / "chat-luong.json", {}), doc(goi / "nhat-ky.json", [])
    ngay = ngay or str(datetime.date.today())
    so = f"{ngay}.{1 + sum(x['ngay'] == ngay for x in nk)}"
    nk.append({"phien_ban": so, "ngay": ngay, "ghi_chu": ghi_chu, "mo_hinh": van_tay(goi), "bo": {b: cl.get(b, {}) for b in co}})
    dong = ["# Các phiên bản", ""]
    for x in reversed(nk):
        dong += [f"## {x['phien_ban']}", "", x["ghi_chu"], "", "| Bộ | Đúng trên ảnh chưa học | Số ảnh |", "|---|---|---|"]
        for b, q in x["bo"].items():
            do = "{:.0%} (đo trên {} ảnh)".format(q["dung"], q["do_tren"]) if q else "chưa đo"
            if q.get("nhan_doi_sau_do"):
                do += f", đo trước khi đổi {q['nhan_doi_sau_do']} nhãn"
            dong.append(f"| {b} | {do} | {q.get('anh', '')} |")
        dong.append("")
    moi = {"nhat-ky.json": json.dumps(nk, ensure_ascii=False, indent=0).encode(), "PHIEN-BAN.md": "\n".join(dong).encode()}
    for f in ("doan.py", "bo.py"):
        moi[f] = (Path(__file__).resolve().parent / f).read_bytes()
    z = None
    if ra:
        ra.mkdir(parents=True, exist_ok=True)
        z = ra / f"{TEN_GOI}-{so}.zip"
        with zipfile.ZipFile(z, "w", zipfile.ZIP_DEFLATED) as o:
            for f in sorted(goi.rglob("*")):
                ten = f.relative_to(goi)
                if f.is_file() and str(ten) not in moi and not any(p == "__pycache__" or p.startswith(".git") for p in ten.parts):
                    o.write(f, f"{TEN_GOI}/{ten}")
            for ten, b in moi.items():
                o.writestr(f"{TEN_GOI}/{ten}", b)
    for ten, b in moi.items():  # chỉ ghi nhận phiên bản khi file zip đã xong
        (goi / ten).write_bytes(b)
    return z


def xem(goi):
    goi = Path(goi)
    nk = doc(goi / "nhat-ky.json", [])
    print("Phiên bản:", nk[-1]["phien_ban"] if nk else "chưa đánh số")
    for b in doan.BO:
        nhan = doc(goi / f"nhan/{nguon(b)}.json")
        if nhan is not None:
            co = sum((goi / f"anh-hoc/{nguon(b)}/{m}.jpg").exists() for m in nhan)
            print(f"{b}: {doan.BO[b].viec}; {len(nhan)} nhãn, {co} có ảnh; {doc(goi / 'chat-luong.json', {}).get(b, 'chưa đo')}")
            if doan.BO[b].lop:
                print("   nhãn:", dict(collections.Counter(nhan.values())), "| nghĩa:", doan.BO[b].lop)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("viec", choices=["xem", "to", "soat", "nhan", "day", "goi"])
    p.add_argument("goi", type=Path)
    p.add_argument("them", nargs="*")
    p.add_argument("--anh", type=Path)
    p.add_argument("--ma", type=lambda t: t.split(","))
    p.add_argument("--thay", action="store_true")
    p.add_argument("--khong-kem", action="store_true", help="day: chỉ thay khi bộ mới đúng bằng hoặc hơn bộ cũ")
    p.add_argument("--ghi-chu")
    a = p.parse_args()
    if a.viec == "xem":
        xem(a.goi)
    elif a.viec == "to":
        hang, trang = to_anh(a.goi, *a.them)
        for k, t in hang.items():
            print(k, t)
        print(*trang, sep="\n")
    elif a.viec == "soat":
        ds, trang = soat(a.goi, *a.them, chon=a.ma)
        for d in ds:
            print("{} | nhãn: {} | máy gọi: {} {}".format(*d))
        print(f"{len(ds)} ảnh.", *trang, sep="\n")
    elif a.viec == "nhan":
        print(sua_nhan(a.goi, a.them[0], doc(a.them[1]), a.anh))
    elif a.viec == "day":
        kq = day(a.goi, a.them[0], float(a.them[1]), a.thay, 0 if a.khong_kem else KEM)
        print(json.dumps(kq, ensure_ascii=False))
        if kq["thieu_luot"]:
            print(f"CHƯA ĐỦ: mới {kq['luot']} lượt, cần ít nhất {DU_LUOT}. Dạy lại với số giây lớn hơn.")
        if kq["thay"]:
            print("Đã thay bộ cũ.")
        elif kq["dung_cu"] is None:
            print("GIỮ bộ cũ: chưa có điểm công bằng của nó để so.")
        else:
            print("GIỮ bộ cũ vì bộ mới kém hơn.")
    else:
        if not a.ghi_chu:
            p.error('goi cần --ghi-chu "đã đổi gì"')
        z = dong_goi(a.goi, a.them[0] if a.them else None, a.ghi_chu)
        print("Phiên bản", doc(a.goi / "nhat-ky.json")[-1]["phien_ban"], z or "đã ghi vào gói, chưa đẩy lên repo")


if __name__ == "__main__":
    main()
