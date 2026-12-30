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


# lop=None: danh sách tên nằm trong mo-hinh/<bộ>-lop.json. nhan: giá trị ghi trong nhan/<bộ>.json ứng với từng lớp.
# kenh_mau: chuẩn hoá sáng tối theo từng kênh màu. guong: lật gương không làm đổi nghĩa.
Bo = namedtuple("Bo", "viec tao co le lop nhan kenh_mau guong")
BO = {
    "ten": Bo("gọi tên biển", mang_sau((32, 64, 128, 192), 192 * 9, .35), (48, 48), 0, None, None, False, False),
    "tocdo": Bo("biển số tốc độ thật, tải trọng hay biển khác", mang_nho, (40, 40), 0, ["đúng", "tải trọng", "biển khác"], None, False, False),
    "camera": Bo("kiểu dáng camera", mang_nho, (40, 40), 0, ["cầu", "hộp trên cần", "thân dài", "không phải"], None, False, True),
    "kdc": Bo("biển khu đông dân cư", mang_sau((24, 48, 96, 96), 96 * 12, .3), (64, 48), .12 / 1.24, ["bảng khác", "khu đông dân cư"], [0, 1], True, False),
    "bangcamera": Bo('bảng "giám sát, xử phạt bằng camera"', mang_sau((20, 40, 72, 96), 96 * 24, .3), (96, 72), .1, ["bảng khác", "bảng báo có camera"], [0, 1], True, False),
}


def danh_sach_lop(ten, thu_muc):
    return BO[ten].lop or json.loads((Path(thu_muc) / f"{ten}-lop.json").read_text(encoding="utf-8"))


def chuan_bi(ten, anh):
    return cat(anh, BO[ten].le, *BO[ten].co)


def thanh_so(ten, lo):
    x = torch.from_numpy(np.stack(lo).astype(np.float32)).permute(0, 3, 1, 2) / 255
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


def main():
    if len(sys.argv) < 3 or sys.argv[1] not in BO:
        sys.exit(__doc__ + "\nBộ: " + "; ".join(f"{k} ({v.viec})" for k, v in BO.items()))
    ten, duong, so = sys.argv[1], Path(sys.argv[2]), int(sys.argv[3]) if len(sys.argv) > 3 else 1
    lop, mang = nap(ten)
    tep = sorted(f for f in duong.iterdir() if f.suffix.lower() in (".jpg", ".jpeg", ".png")) if duong.is_dir() else [duong]
    for f in tep:
        anh = cv2.imread(str(f))
        if anh is None or min(anh.shape[:2]) < 4:
            print(f.name, "không đọc được ảnh", sep="\t")
            continue
        p = cham(ten, mang, [chuan_bi(ten, anh)])[0]
        print(f.name, " | ".join(f"{lop[q]} {p[q]:.2f}" for q in np.argsort(-p)[:so]), sep="\t")


if __name__ == "__main__":
    main()
