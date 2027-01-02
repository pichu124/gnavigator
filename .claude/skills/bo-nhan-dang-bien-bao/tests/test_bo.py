"""Kiểm tra bo.py bằng một gói giả vẽ bằng máy (không có ảnh thật nào). Chạy: python -m unittest discover -s tests"""
import json
import shutil
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest import mock

import cv2
import numpy as np
import torch

SKILL = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(SKILL / "scripts"))
import bo  # noqa: E402

NHAN = ("đúng", "tải trọng", "biển khác")


def ve(nhan, rng):
    """Một tấm 60x60: tròn đỏ, vuông xanh hoặc tam giác vàng, có nhiễu."""
    a = np.full((60, 60, 3), int(rng.integers(60, 180)), np.uint8)
    if nhan == "đúng":
        cv2.circle(a, (30, 30), 22, (30, 30, 210), 6)
    elif nhan == "tải trọng":
        cv2.rectangle(a, (10, 10), (50, 50), (200, 90, 20), -1)
    else:
        cv2.fillPoly(a, [np.array([[30, 8], [54, 50], [6, 50]])], (20, 190, 230))
    return np.clip(a + rng.normal(0, 8, a.shape), 0, 255).astype(np.uint8)


def goi_gia(goc, moi_lop=50):
    """Gói tối thiểu có bộ `tocdo`: ảnh, nhãn, chưa có mô hình."""
    rng = np.random.default_rng(1)
    goi = Path(goc) / "goi"
    for d in ("mo-hinh", "nhan", "anh-hoc/tocdo"):
        (goi / d).mkdir(parents=True)
    nhan = {}
    for k in range(moi_lop * 3):
        nhan[str(1000 + k)] = NHAN[k % 3]
        cv2.imwrite(str(goi / f"anh-hoc/tocdo/{1000 + k}.jpg"), ve(NHAN[k % 3], rng))
    (goi / "nhan/tocdo.json").write_text(json.dumps(nhan, ensure_ascii=False))
    return goi


class Bo(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.goc = tempfile.mkdtemp()
        cls.mau = goi_gia(cls.goc)
        cls.kq = bo.day(cls.mau, "tocdo", 8)

    @classmethod
    def tearDownClass(cls):
        shutil.rmtree(cls.goc)

    def setUp(self):
        self.tam = Path(tempfile.mkdtemp())
        self.goi = self.tam / "goi"
        shutil.copytree(self.mau, self.goi)

    def tearDown(self):
        shutil.rmtree(self.tam)

    def test_day_ra_bo_doc_dung_anh_chua_hoc(self):
        self.assertTrue(self.kq["thay"])
        self.assertGreater(self.kq["dung_moi"], 0.8)
        self.assertGreater(self.kq["de_rieng"], 5)

    def test_anh_de_rieng_khong_doi_khi_them_anh(self):
        cu = {i for i in map(str, range(500)) if bo.de_rieng(i)}
        moi = {i for i in map(str, range(900)) if bo.de_rieng(i)}
        self.assertEqual(cu, {i for i in moi if int(i) < 500})

    def goi_camera(self, sach):
        """Thêm bộ `camera` có sẵn mô hình (chưa dạy gì) vào gói giả."""
        (self.goi / "anh-hoc/camera").mkdir()
        lop, rng, nhan = bo.doan.BO["camera"].lop, np.random.default_rng(3), {}
        for k in range(120):
            nhan[str(k)] = lop[k % 4]
            cv2.imwrite(str(self.goi / f"anh-hoc/camera/{k}.jpg"), ve(NHAN[k % 3], rng))
        (self.goi / "nhan/camera.json").write_text(json.dumps(nhan, ensure_ascii=False))
        torch.manual_seed(7)
        mang = bo.doan.BO["camera"].tao(4)
        torch.save(mang.state_dict(), self.goi / "mo-hinh/camera.pt")
        cl = json.loads((self.goi / "chat-luong.json").read_text())
        cl["camera"] = {"dung": 0, "sach": sach}
        (self.goi / "chat-luong.json").write_text(json.dumps(cl))
        return mang.state_dict()

    def test_camera_hoc_tiep_tu_bo_dang_co(self):
        truoc = self.goi_camera(True)
        self.assertTrue(bo.day(self.goi, "camera", 0, thay=True)["thay"])
        sau = torch.load(self.goi / "mo-hinh/camera.pt", weights_only=True)
        self.assertTrue(all(torch.equal(truoc[k], sau[k]) for k in truoc))

    def test_hoc_tiep_tu_bo_tung_hoc_anh_thu_thi_van_khong_sach(self):
        self.goi_camera(False)
        bo.day(self.goi, "camera", 0, thay=True)
        self.assertFalse(json.loads((self.goi / "chat-luong.json").read_text())["camera"]["sach"])

    def test_giu_bo_cu_neu_bo_moi_kem_hon(self):
        truoc = (self.goi / "mo-hinh/tocdo.pt").read_bytes()
        kq = bo.day(self.goi, "tocdo", 0)
        self.assertFalse(kq["thay"])
        self.assertEqual(truoc, (self.goi / "mo-hinh/tocdo.pt").read_bytes())

    def test_bo_cu_tung_hoc_anh_thu_thi_khong_lay_diem_do_ra_so(self):
        cl = self.goi / "chat-luong.json"
        d = json.loads(cl.read_text())
        self.assertTrue(d["tocdo"]["sach"])  # bộ do công cụ dạy chưa từng thấy ảnh thử
        cl.write_text("{}")
        kq = bo.day(self.goi, "tocdo", 0)
        self.assertIsNone(kq["dung_cu"])
        self.assertFalse(kq["thay"])  # không có gì để so thì để người quyết
        cl.write_text(json.dumps({"tocdo": {"dung": .1, "do_tren": 9, "anh": 9}}))
        self.assertEqual(bo.day(self.goi, "tocdo", 0)["dung_cu"], .1)  # điểm đo chéo ghi sẵn

    def test_khong_kem_thi_kem_mot_chut_cung_giu_bo_cu(self):
        diem = iter([.9, .895, .895, .9, .895, .895])  # bộ cũ, bộ mới, bộ mới trên mọi loại
        with mock.patch.object(bo, "do_dung", side_effect=lambda *a: next(diem)):
            self.assertTrue(bo.day(self.goi, "tocdo", 0)["thay"])
            self.assertFalse(bo.day(self.goi, "tocdo", 0, kem=0)["thay"])

    def test_van_tay_chi_doi_khi_mo_hinh_doi(self):
        bo.dong_goi(self.goi, None, "a", "2026-12-30")
        bo.sua_nhan(self.goi, "tocdo", {"1000": "biển khác"})
        bo.dong_goi(self.goi, None, "sửa nhãn", "2026-12-30")
        bo.day(self.goi, "tocdo", 0, thay=True)
        bo.dong_goi(self.goi, None, "dạy lại", "2026-12-30")
        a, b, c = [x["mo_hinh"] for x in json.loads((self.goi / "nhat-ky.json").read_text())]
        self.assertEqual(a, b)
        self.assertNotEqual(b, c)

    def test_bao_khi_day_chua_du_luot(self):
        self.assertTrue(bo.day(self.goi, "tocdo", 0)["thieu_luot"])

    def test_soat_chi_ra_anh_may_goi_khac_nhan(self):
        sua = {"1000": "tải trọng"}  # ảnh này thật ra là "đúng"
        bo.sua_nhan(self.goi, "tocdo", sua)
        ds, trang = bo.soat(self.goi, "tocdo", self.tam / "soat.png")
        self.assertEqual(ds[0][:3], ("1000", "tải trọng", "đúng"))
        self.assertTrue(trang[0].exists())
        ds, _ = bo.soat(self.goi, "tocdo", self.tam / "soat.png", ["1003", "1004"])
        self.assertEqual([x[0] for x in ds], ["1003", "1004"])

    def test_sua_nhan_them_doi_va_bo(self):
        anh = self.tam / "anh"
        anh.mkdir()
        cv2.imwrite(str(anh / "9.jpg"), ve("đúng", np.random.default_rng(2)))
        dem = bo.sua_nhan(self.goi, "tocdo", {"9": "đúng", "1000": "biển khác", "1001": None, "không-có": None}, anh)
        nhan = json.loads((self.goi / "nhan/tocdo.json").read_text())
        self.assertEqual(dem, {"thêm": 1, "đổi": 1, "bỏ": 1, "không thấy mã": 1})
        self.assertEqual((nhan["9"], nhan["1000"]), ("đúng", "biển khác"))
        self.assertNotIn("1001", nhan)
        self.assertTrue((self.goi / "anh-hoc/tocdo/9.jpg").exists())

    def test_khong_nhan_nhan_moi_khi_thieu_anh(self):
        with self.assertRaisesRegex(SystemExit, "thiếu ảnh"):
            bo.sua_nhan(self.goi, "tocdo", {"77": "đúng"}, None)

    def test_khong_ro_khong_thanh_mot_loai_bien(self):
        self.assertIsNone(bo.ten_nhan("ten", "không rõ"))
        self.assertEqual(bo.ten_nhan("ten", "ngã ba"), "ngã ba")

    def goi_ten(self, lop1, lop2):
        """Gói có hai bộ đọc tên `ten` và `ten2`, chưa dạy gì."""
        torch.manual_seed(5)
        for b, lop in (("ten", lop1), ("ten2", lop2)):
            torch.save(bo.doan.BO[b].tao(len(lop)).state_dict(), self.goi / f"mo-hinh/{b}.pt")
            (self.goi / f"mo-hinh/{b}-lop.json").write_text(json.dumps(lop, ensure_ascii=False))
        rng = np.random.default_rng(4)
        (self.goi / "anh-hoc/ten").mkdir()
        (self.goi / "nhan/ten.json").write_text(json.dumps({str(k): lop1[k % 2] for k in range(60)}, ensure_ascii=False))
        for k in range(60):
            cv2.imwrite(str(self.goi / f"anh-hoc/ten/{k}.jpg"), ve(NHAN[k % 2], rng))
        return [ve(n, rng) for n in NHAN]

    def rieng(self, b, x):
        lop, mang = bo.doan.nap(b, self.goi / "mo-hinh")
        return lop, bo.doan.cham(b, mang, [bo.doan.chuan_bi(b, a) for a in x])

    def test_doc_ten_lay_trung_binh_hai_bo_theo_ten_lop(self):
        x = self.goi_ten(["khác", "a", "b"], ["khác", "b", "a"])
        (_, p), (_, q) = self.rieng("ten", x), self.rieng("ten2", x)
        lop, ham = bo.doan.nap_doc("ten", self.goi / "mo-hinh")
        self.assertEqual(lop, ["khác", "a", "b"])
        np.testing.assert_allclose(ham(x), (p + q[:, [0, 2, 1]]) / 2, atol=1e-5)

    def test_bo_kem_chua_biet_loai_moi_thi_khong_keo_diem_xuong(self):
        x = self.goi_ten(["khác", "a", "mới"], ["khác", "a"])
        p = self.rieng("ten", x)[1]
        with mock.patch.object(bo.doan, "cham", side_effect=lambda b, *_: np.array([[.1, .1, .8]]) if b == "ten" else np.array([[.3, .7]])):
            np.testing.assert_allclose(bo.doan.nap_doc("ten", self.goi / "mo-hinh")[1](x[:1]), [[.1, .1, .8]])
        self.assertEqual(p.shape[1], 3)

    def test_khong_co_bo_kem_thi_doc_bang_mot_bo(self):
        x = self.goi_ten(["khác", "a"], ["khác", "a"])
        (self.goi / "mo-hinh/ten2.pt").unlink()
        np.testing.assert_allclose(bo.doan.nap_doc("ten", self.goi / "mo-hinh")[1](x), self.rieng("ten", x)[1], atol=1e-6)

    def test_bo_kem_hoc_tiep_giu_phan_da_biet_khi_them_loai(self):
        self.goi_ten(["a", "b"], ["b"])
        truoc = torch.load(self.goi / "mo-hinh/ten2.pt", weights_only=True)
        bo.day(self.goi, "ten2", 0, thay=True)
        sau = torch.load(self.goi / "mo-hinh/ten2.pt", weights_only=True)
        self.assertEqual(json.loads((self.goi / "mo-hinh/ten2-lop.json").read_text()), ["a", "b"])
        torch.testing.assert_close(sau["dau.weight"][1].float(), truoc["dau.weight"][0], atol=1e-3, rtol=1e-3)
        torch.testing.assert_close(sau["vi_tri"].float(), truoc["vi_tri"], atol=1e-3, rtol=1e-3)

    def test_bo_kem_di_cung_nhan_cua_bo_ten(self):
        self.goi_ten(["a", "b"], ["a", "b"])
        with self.assertRaisesRegex(SystemExit, "ten"):
            bo.sua_nhan(self.goi, "ten2", {"0": "b"})
        bo.dong_goi(self.goi, None, "có bộ kèm", "2026-12-30")
        self.assertIn("ten2", json.loads((self.goi / "nhat-ky.json").read_text())[-1]["bo"])

    def test_nhan_la_thi_noi_ro_nhan_nao_duoc_dung(self):
        with self.assertRaisesRegex(SystemExit, "tải trọng"):
            bo.sua_nhan(self.goi, "tocdo", {"1000": "taxi"})

    def test_to_anh_moi_nhan_mot_hang(self):
        hang, trang = bo.to_anh(self.goi, "tocdo", self.tam / "to.png")
        self.assertEqual(set(hang.values()), set(NHAN))
        self.assertEqual(len(trang), 1)
        self.assertIsNotNone(cv2.imread(str(trang[0])))

    def test_to_anh_nhieu_nhan_thi_chia_trang(self):
        _, trang = bo.to_anh(self.goi, "tocdo", self.tam / "to.png", hang_moi_trang=2)
        self.assertEqual([cv2.imread(str(p)).shape[0] for p in trang], [168, 84])

    def test_dong_goi_co_nhat_ky_va_ma_chay(self):
        z = bo.dong_goi(self.goi, self.tam, "thử lần đầu", "2026-12-30")
        z2 = bo.dong_goi(self.goi, self.tam, "thử lần hai", "2026-12-30")
        self.assertNotEqual(z, z2)
        ten = zipfile.ZipFile(z2).namelist()
        for f in ("mo-hinh/tocdo.pt", "nhan/tocdo.json", "doan.py", "bo.py", "nhat-ky.json", "PHIEN-BAN.md"):
            self.assertIn("bo-nhan-dang-bien-bao/" + f, ten)
        nk = json.loads((self.goi / "nhat-ky.json").read_text())
        self.assertEqual([x["ghi_chu"] for x in nk], ["thử lần đầu", "thử lần hai"])
        self.assertGreater(nk[-1]["bo"]["tocdo"]["dung"], 0.8)

    def test_dong_goi_trong_repo_rieng_tu_ghi_thang_vao_goi(self):
        self.assertIsNone(bo.dong_goi(self.goi, None, "không cần zip", "2026-12-30"))
        self.assertEqual(json.loads((self.goi / "nhat-ky.json").read_text())[-1]["phien_ban"], "2026-12-30.1")
        for f in ("bo.py", "doan.py"):
            self.assertEqual((self.goi / f).read_bytes(), (SKILL / "scripts" / f).read_bytes())

    def test_zip_khong_mang_theo_file_an_cua_git(self):
        (self.goi / ".git").mkdir()
        (self.goi / ".git/config").write_text("x")
        (self.goi / ".gitignore").write_text("x")
        z = bo.dong_goi(self.goi, self.tam, "x", "2026-12-30")
        self.assertFalse([t for t in zipfile.ZipFile(z).namelist() if "/.git" in t])

    def test_dong_goi_tu_tao_thu_muc_ra(self):
        self.assertTrue(bo.dong_goi(self.goi, self.tam / "chua/co", "x", "2026-12-30").exists())

    def test_dong_goi_hong_thi_khong_ghi_phien_ban(self):
        with mock.patch.object(bo.zipfile, "ZipFile", side_effect=OSError("hết chỗ")), self.assertRaises(OSError):
            bo.dong_goi(self.goi, self.tam, "x", "2026-12-30")
        self.assertFalse((self.goi / "nhat-ky.json").exists())
        self.assertFalse((self.goi / "PHIEN-BAN.md").exists())

    def test_phien_ban_noi_ro_khi_nhan_doi_sau_lan_do(self):
        bo.sua_nhan(self.goi, "tocdo", {"1000": "biển khác"})
        z = bo.dong_goi(self.goi, self.tam, "x", "2026-12-30")
        self.assertIn("đo trước khi đổi 1 nhãn", zipfile.ZipFile(z).read("bo-nhan-dang-bien-bao/PHIEN-BAN.md").decode())

    def test_khong_dong_goi_mo_hinh_hong(self):
        (self.goi / "mo-hinh/tocdo.pt").write_bytes(b"hong")
        with self.assertRaisesRegex(SystemExit, "tocdo"):
            bo.dong_goi(self.goi, self.tam, "hỏng", "2026-12-30")
        self.assertEqual(list(self.tam.glob("*.zip")), [])

    def test_khong_ghi_vao_repo_cong_khai(self):
        repo = self.tam / "repo"
        (repo / ".claude/skills/bo-nhan-dang-bien-bao").mkdir(parents=True)
        (repo / "ra").mkdir()
        with self.assertRaisesRegex(SystemExit, "công khai"):
            bo.dong_goi(self.goi, repo / "ra", "lạc chỗ", "2026-12-30")
        for f in (bo.to_anh, bo.soat):
            with self.assertRaisesRegex(SystemExit, "công khai"):
                f(self.goi, "tocdo", repo / "to.png")
        shutil.copytree(self.goi, repo / "goi")
        with self.assertRaisesRegex(SystemExit, "công khai"):
            bo.day(repo / "goi", "tocdo", 1)

    def test_goi_giai_nen_ra_tu_chay_duoc(self):
        z = bo.dong_goi(self.goi, self.tam, "chạy thử", "2026-12-30")
        zipfile.ZipFile(z).extractall(self.tam / "moi")
        g = self.tam / "moi/bo-nhan-dang-bien-bao"
        r = subprocess.run([sys.executable, str(g / "doan.py"), "tocdo", str(g / "anh-hoc/tocdo/1000.jpg")], capture_output=True, text=True)
        self.assertIn("đúng", r.stdout, r.stderr)
        truoc = (g / "bo.py").read_bytes()
        r = subprocess.run([sys.executable, str(g / "bo.py"), "goi", str(g), "--ghi-chu", "lần nữa"], capture_output=True, text=True)
        self.assertEqual(json.loads((g / "nhat-ky.json").read_text())[-1]["ghi_chu"], "lần nữa", r.stderr)
        self.assertEqual((g / "bo.py").read_bytes(), truoc)


if __name__ == "__main__":
    unittest.main()
