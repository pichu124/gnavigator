"""Dùng các bộ nhận dạng đã dạy.

    python doan.py <bộ> <ảnh hoặc thư mục ảnh> [số kết quả mỗi ảnh]

Ảnh đưa vào là ảnh đã cắt sát MỘT biển hoặc MỘT camera, không phải ảnh cả con đường.
Thư mục `mo-hinh/` phải nằm cạnh file này.
"""
import json
import sys
from collections import namedtuple
from pathlib import Path

import cv2
import numpy as np
import torch
import torch.nn as nn

MO_HINH = Path(__file__).resolve().parent / "mo-hinh"


def cat(anh, le, rong, cao):
    """Bỏ `le` phần viền mỗi cạnh rồi thu về rong x cao."""
    h, w = anh.shape[:2]
    if le:
        y, x = int(h * le), int(w * le)
        anh = anh[y:max(int(h * (1 - le)), y + 2), x:max(int(w * (1 - le)), x + 2)]
    nho = min(anh.shape[:2]) > min(rong, cao)
    return cv2.resize(anh, (rong, cao), interpolation=cv2.INTER_AREA if nho else cv2.INTER_CUBIC)


def _khoi(vao, ra):
    return nn.Sequential(nn.Conv2d(vao, ra, 3, padding=1, bias=False), nn.BatchNorm2d(ra), nn.ReLU(), nn.MaxPool2d(2))


def mang_nho(n):
    lop, vao = [], 3
    for ra in (16, 32, 64):
        lop += [nn.Conv2d(vao, ra, 3, padding=1), nn.BatchNorm2d(ra), nn.ReLU(), nn.MaxPool2d(2)]
        vao = ra
    return nn.Sequential(*lop, nn.Flatten(), nn.Dropout(.4), nn.Linear(64 * 25, 64), nn.ReLU(), nn.Dropout(.3), nn.Linear(64, n))


def mang_sau(kenh, cuoi, bo):
    def tao(n):
        k = (3, *kenh)
        return nn.Sequential(*[_khoi(a, b) for a, b in zip(k, k[1:])], nn.Flatten(), nn.Dropout(bo), nn.Linear(cuoi, n))
    return tao


def _lop(vao, ra, k, buoc=1, nhom=1, kich_hoat=True):
    return [nn.Conv2d(vao, ra, k, buoc, k // 2, groups=nhom, bias=False), nn.BatchNorm2d(ra)] + [nn.ReLU()] * kich_hoat


class _Nghich(nn.Sequential):
    """Khối của MobileNetV4: lọc từng kênh (dau), nở kênh, lọc từng kênh (giua), thu lại; cộng đầu vào nếu cùng cỡ."""

    def __init__(self, vao, no, ra, dau=0, giua=0, buoc=1):
        super().__init__(*(_lop(vao, vao, dau, nhom=vao, kich_hoat=False) if dau else []), *_lop(vao, no, 1),
                         *(_lop(no, no, giua, buoc, no) if giua else []), *_lop(no, ra, 1, kich_hoat=False))
        self.cong = buoc == 1 and vao == ra

    def forward(self, x):
        return x + super().forward(x) if self.cong else super().forward(x)


def mang_quen(n):
    """MobileNetV4 cỡ nhỏ (arXiv 2404.10518). Bộ trong gói học tiếp từ trọng số ImageNet của timm, giấy phép Apache 2.0."""
    return nn.Sequential(
        *_lop(3, 32, 3, 2), *_lop(32, 32, 3, 2), *_lop(32, 32, 1), *_lop(32, 96, 3, 2), *_lop(96, 64, 1),
        _Nghich(64, 192, 96, 5, 5, 2), *[_Nghich(96, 192, 96, giua=3) for _ in range(4)], _Nghich(96, 384, 96, 3),
        _Nghich(96, 576, 128, 3, 3, 2), _Nghich(128, 512, 128, 5, 5), _Nghich(128, 512, 128, giua=5), _Nghich(128, 384, 128, giua=5),
        _Nghich(128, 512, 128, giua=3), _Nghich(128, 512, 128, giua=3),
        *_lop(128, 960, 1), nn.AdaptiveAvgPool2d(1), *_lop(960, 1280, 1), nn.Flatten(), nn.Linear(1280, n))


class _KhoiNhin(nn.Module):
    def __init__(self, rong, dau):
        super().__init__()
        self.dau, self.chuan1, self.chuan2 = dau, nn.LayerNorm(rong, 1e-6), nn.LayerNorm(rong, 1e-6)
        self.qkv, self.ra = nn.Linear(rong, rong * 3), nn.Linear(rong, rong)
        self.no, self.thu = nn.Linear(rong, rong * 4), nn.Linear(rong * 4, rong)
        self.he1, self.he2 = nn.Parameter(torch.ones(rong)), nn.Parameter(torch.ones(rong))

    def forward(self, x):
        b, n, r = x.shape
        q, k, v = self.qkv(self.chuan1(x)).view(b, n, 3, self.dau, r // self.dau).permute(2, 0, 3, 1, 4)
        x = x + self.he1 * self.ra(nn.functional.scaled_dot_product_attention(q, k, v).transpose(1, 2).reshape(b, n, r))
        return x + self.he2 * self.thu(nn.functional.gelu(self.no(self.chuan2(x))))


class mang_nhin(nn.Module):
    """DINOv2 cỡ nhỏ (ViT-S/14, arXiv 2304.07193) cho ảnh 112x112. Bộ trong gói học tiếp từ trọng số của Meta, giấy phép Apache 2.0."""

    def __init__(self, n, rong=384, tang=12, dau=6):
        super().__init__()
        self.o = nn.Conv2d(3, rong, 14, 14)
        self.chung = nn.Parameter(torch.zeros(1, 1, rong))
        self.vi_tri = nn.Parameter(torch.randn(1, 65, rong) * .02)
        self.tang = nn.Sequential(*[_KhoiNhin(rong, dau) for _ in range(tang)])
        self.chuan, self.dau = nn.LayerNorm(rong, 1e-6), nn.Linear(rong * 2, n)

    def forward(self, x):
        x = self.o(x).flatten(2).transpose(1, 2)
        x = self.chuan(self.tang(torch.cat([self.chung.expand(len(x), -1, -1), x], 1) + self.vi_tri))
        return self.dau(torch.cat([x[:, 0], x[:, 1:].mean(1)], 1))


# lop=None: danh sách tên nằm trong mo-hinh/<bộ>-lop.json. nhan: giá trị ghi trong nhan/<bộ>.json ứng với từng lớp.
# kenh_mau: chuẩn hoá sáng tối theo từng kênh màu. guong: lật gương không làm đổi nghĩa.
# hoc_tiep: dạy lại thì đi tiếp từ mô hình đang có trong gói, vì mạng này cần được dạy trước bằng rất nhiều ảnh.
# nguon: dùng chung nhãn và ảnh của bộ nào. kem: bộ đọc cùng, lấy điểm trung bình (`nap_doc`).
# lo, toc_do: số ảnh mỗi lượt và tốc độ học. mau_goc: chuẩn hoá màu như ImageNet.
Bo = namedtuple("Bo", "viec tao co le lop nhan kenh_mau guong hoc_tiep nguon kem lo toc_do mau_goc", defaults=[False, None, None, 96, 4e-4, False])
BO = {
    "ten": Bo("gọi tên biển", mang_sau((32, 64, 128, 192), 192 * 9, .35), (48, 48), 0, None, None, False, False, kem="ten2"),
    "ten2": Bo("gọi tên biển, bộ lớn đọc kèm `ten`", mang_nhin, (112, 112), 0, None, None, False, False, True, nguon="ten", lo=32, toc_do=2e-5, mau_goc=True),
    "tocdo": Bo("biển số tốc độ thật, tải trọng hay biển khác", mang_nho, (40, 40), 0, ["đúng", "tải trọng", "biển khác"], None, False, False),
    "camera": Bo("kiểu dáng camera", mang_quen, (96, 96), 0, ["cầu", "hộp trên cần", "thân dài", "không phải"], None, False, True, True),
    "kdc": Bo("biển khu đông dân cư", mang_sau((24, 48, 96, 96), 96 * 12, .3), (64, 48), .12 / 1.24, ["bảng khác", "khu đông dân cư"], [0, 1], True, False),
    "bangcamera": Bo('bảng "giám sát, xử phạt bằng camera"', mang_sau((20, 40, 72, 96), 96 * 24, .3), (96, 72), .1, ["bảng khác", "bảng báo có camera"], [0, 1], True, False),
}


def danh_sach_lop(ten, thu_muc):
    return BO[ten].lop or json.loads((Path(thu_muc) / f"{ten}-lop.json").read_text(encoding="utf-8"))


def chuan_bi(ten, anh):
    if BO[ten].mau_goc and max(anh.shape[:2]) > 90:  # ảnh học được lưu cỡ 90, đưa ảnh nét hơn vào là lạ với nó
        f = 90 / max(anh.shape[:2])
        anh = cv2.resize(anh, None, fx=f, fy=f, interpolation=cv2.INTER_AREA)
    if BO[ten].mau_goc:  # phóng kiểu INTER_LINEAR như lúc dạy, kiểu khác làm đổi kết quả
        return cv2.resize(anh.astype(np.float32), BO[ten].co, interpolation=cv2.INTER_LINEAR)
    return cat(anh, BO[ten].le, *BO[ten].co)


def thanh_so(ten, lo):
    x = torch.from_numpy(np.stack(lo).astype(np.float32)).permute(0, 3, 1, 2) / 255
    if BO[ten].mau_goc:
        return (x.flip(1) - torch.tensor([.485, .456, .406]).view(3, 1, 1)) / torch.tensor([.229, .224, .225]).view(3, 1, 1)
    chieu = (2, 3) if BO[ten].kenh_mau else (1, 2, 3)
    return (x - x.mean(chieu, keepdim=True)) / (x.std(chieu, keepdim=True) + .05)


def cham(ten, mang, lo):
    """Điểm từng lớp cho một lô ảnh đã chuẩn bị."""
    mang.eval()
    ra = []
    with torch.no_grad():
        for k in range(0, len(lo), 256):
            x = thanh_so(ten, lo[k:k + 256])
            p = mang(x).softmax(1)
            ra.append((p + mang(x.flip(3)).softmax(1)) / 2 if BO[ten].guong else p)
    return torch.cat(ra).numpy()


def nap(ten, thu_muc=None):
    """(danh sách lớp, mạng) của một bộ đã dạy."""
    thu_muc = Path(thu_muc or MO_HINH)
    lop = danh_sach_lop(ten, thu_muc)
    mang = BO[ten].tao(len(lop))
    mang.load_state_dict(torch.load(thu_muc / f"{ten}.pt", map_location="cpu", weights_only=True))
    return lop, mang


def nap_doc(ten, thu_muc=None):
    """(danh sách lớp, hàm: các ảnh đã cắt → điểm từng lớp). Có bộ kèm trong gói thì lấy trung bình hai bộ."""
    thu_muc, kem = Path(thu_muc or MO_HINH), BO[ten].kem
    lop, mang = nap(ten, thu_muc)
    lop2, mang2 = nap(kem, thu_muc) if kem and (thu_muc / f"{kem}.pt").exists() else (None, None)

    def ham(anh):
        p = cham(ten, mang, [chuan_bi(ten, a) for a in anh])
        if lop2 is None:
            return p
        q = cham(kem, mang2, [chuan_bi(kem, a) for a in anh])
        q = np.stack([q[:, lop2.index(t)] if t in lop2 else np.zeros(len(q), q.dtype) for t in lop], 1)
        la = np.array([t not in lop2 for t in lop])[p.argmax(1)]  # loại mới mà bộ kèm chưa học thì chỉ nghe bộ chính
        return np.where(la[:, None], p, (p + q) / 2)
    return lop, ham


def main():
    if len(sys.argv) < 3 or sys.argv[1] not in BO:
        sys.exit(__doc__ + "\nBộ: " + "; ".join(f"{k} ({v.viec})" for k, v in BO.items()))
    ten, duong, so = sys.argv[1], Path(sys.argv[2]), int(sys.argv[3]) if len(sys.argv) > 3 else 1
    lop, ham = nap_doc(ten)
    tep = sorted(f for f in duong.iterdir() if f.suffix.lower() in (".jpg", ".jpeg", ".png")) if duong.is_dir() else [duong]
    for f in tep:
        anh = cv2.imread(str(f))
        if anh is None or min(anh.shape[:2]) < 4:
            print(f.name, "không đọc được ảnh", sep="\t")
            continue
        p = ham([anh])[0]
        print(f.name, " | ".join(f"{lop[q]} {p[q]:.2f}" for q in np.argsort(-p)[:so]), sep="\t")


if __name__ == "__main__":
    main()
