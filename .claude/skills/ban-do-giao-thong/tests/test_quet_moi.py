"""Kiểm tra phần chọn và ghi của lần quét hằng tháng (không gọi mạng, không cần mô hình)."""
import base64
import gzip
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
import quet_moi as q  # noqa: E402


def doc(ten, diem=.95, **k):
    return {"id": "1", "anh": "9", "ten": ten, "diem": diem, **k}


class DeXuat(unittest.TestCase):
    def test_bien_khong_ten_phai_doc_chac(self):
        self.assertEqual(q.de_xuat({"goc": None}, doc("đi chậm")), ("đi chậm", True))
        self.assertIsNone(q.de_xuat({"goc": None}, doc("đi chậm", .7)))
        self.assertEqual(q.de_xuat({"goc": None}, doc("khu đông dân cư", .65)), ("khu đông dân cư", True))
        self.assertIsNone(q.de_xuat({"goc": None}, doc(None)))

    def test_loai_khong_soat_can_hai_ben_cung_y(self):
        self.assertEqual(q.de_xuat({"goc": "cấm đỗ"}, doc("cấm đỗ")), ("cấm đỗ", False))
        self.assertIsNone(q.de_xuat({"goc": "cấm đỗ"}, doc("đi chậm")))

    def test_bien_app_bao_thi_luon_phai_soat(self):
        self.assertEqual(q.de_xuat({"goc": "tốc độ 50"}, doc("tốc độ 60")), ("tốc độ 60", True))
        self.assertEqual(q.de_xuat({"goc": "tốc độ 50"}, doc("tốc độ 60", .4)), ("tốc độ 50", True))
        self.assertEqual(q.de_xuat({"goc": "gia súc"}, doc(None)), ("gia súc", True))

    def test_camera_va_thu_khong_co_anh(self):
        self.assertEqual(q.de_xuat({"goc": "camera"}, doc("camera cầu")), ("camera cầu", True))
        self.assertIsNone(q.de_xuat({"goc": "camera"}, doc(None)))
        self.assertIsNone(q.de_xuat({"goc": "tốc độ 50"}, {"id": "1", "ten": None}))


class Soat(unittest.TestCase):
    DS = [["a", "đi chậm"], ["b", "đi chậm"], ["c", "dốc"], ["d", "dốc"]]

    def test_bo_va_doi_ten(self):
        self.assertEqual(q.ap_soat(self.DS, {"da_soat": 4, "bo": "0 2-3", "doi": {"trẻ em": "1"}}), {"a": None, "b": "trẻ em", "c": None, "d": None})

    def test_chua_soat_het_thi_dung(self):
        for s in ({}, {"da_soat": 3}):
            with self.assertRaises(SystemExit):
                q.ap_soat(self.DS, s)


class Kho(unittest.TestCase):
    def test_trung_cung_loai_trong_25_m(self):
        g = q.gan_tu_nguon([{"loai": "dốc", "lat": "21", "lon": "105"}], [
            {"nhom": "camera", "loai": "camera cầu", "gia_tri": "", "lat": "21.1", "lon": "105"},
            {"nhom": "biển", "loai": "giới hạn tốc độ", "gia_tri": "50", "lat": "21.2", "lon": "105"},
            {"nhom": "biển", "loai": "đọc nhầm", "gia_tri": "", "lat": "21.3", "lon": "105"}])
        self.assertTrue(q.da_co(g, "dốc", 21.0002, 105))
        self.assertFalse(q.da_co(g, "dốc", 21.0003, 105))
        self.assertFalse(q.da_co(g, "đi chậm", 21, 105))
        self.assertTrue(q.da_co(g, "camera thân dài", 21.1, 105))
        self.assertTrue(q.da_co(g, "tốc độ 50", 21.2, 105))
        self.assertFalse(q.da_co(g, "tốc độ 60", 21.2, 105))
        self.assertTrue(q.da_co(g, "tốc độ 60", 21.3, 105))

    def test_so_da_xem_chi_them_ma_moi(self):
        with tempfile.TemporaryDirectory() as t:
            (Path(t) / "ban-do-giao-thong/da-quet").mkdir(parents=True)
            with gzip.open(Path(t) / "ban-do-giao-thong/da-quet/2026-01-01.txt.gz", "wt") as f:
                f.write("1\n2\n")
            q.ghi_so(t, {"2", "3"})
            q.ghi_so(t, {"4"})
            self.assertEqual(q.so_da_xem(t), {"1", "2", "3", "4"})
            self.assertEqual(len(list((Path(t) / "ban-do-giao-thong/da-quet").iterdir())), 2)

    def test_khung_doc_hinh_vuong(self):
        zz = lambda n: (n << 1) ^ (n >> 31)  # noqa: E731
        geo = bytes([9, zz(10), zz(20), 26, zz(30), 0, 0, zz(40), zz(-30), 0, 15])
        vat = bytes([0x22, len(geo)]) + geo
        lop = bytes([0x12, len(vat)]) + vat + bytes([0x28, 100])
        self.assertEqual(q.khung(base64.b64encode(bytes([0x1A, len(lop)]) + lop)), [.1, .2, .4, .6])


if __name__ == "__main__":
    unittest.main()
