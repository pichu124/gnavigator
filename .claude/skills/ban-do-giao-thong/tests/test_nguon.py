"""Kiểm tra việc thêm điểm quét mới và việc đếm để không rơi điểm nào."""
import csv
import gzip
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from test_gop import anh, osm  # noqa: E402

import gop  # noqa: E402
import them  # noqa: E402
import xuat  # noqa: E402

DAU = "nhom,loai,lat,lon,ma"


class Them(unittest.TestCase):
    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.t = Path(t.name)
        self.kho = self.t / "a.csv.gz"
        with gzip.open(self.kho, "wt", encoding="utf-8") as f:
            f.write(DAU + "\nbiển,cấm đỗ,21,105,1\nbiển,cấm đỗ,21,106,2\n")
        with gzip.open(self.t / "b.csv.gz", "wt", encoding="utf-8") as f:
            f.write("khac,cot\n1,2\n")

    def them(self, *dong):
        (self.t / "moi.csv").write_text("\n".join(dong) + "\n", encoding="utf-8")
        return them.them(self.t / "moi.csv", self.t)

    def doc(self):
        with gzip.open(self.kho, "rt", encoding="utf-8", newline="") as f:
            return [(r["ma"], r["loai"]) for r in csv.DictReader(f)]

    def test_xoa_theo_ma(self):
        self.them(DAU, "biển,cấm đỗ,22,106,3")
        (self.t / "xoa.txt").write_text("3\n99\n")
        self.assertEqual(them.xoa(self.t / "xoa.txt", self.t), 1)
        self.assertEqual(them.xoa(self.t / "xoa.txt", self.t), 0)

    def test_giu_dong_cu_them_dong_moi_va_thay_dong_cung_ma(self):
        self.assertEqual(self.them(DAU, "biển,cấm dừng,21,106,2", "biển,cấm đỗ,22,106,3"), ("a.csv.gz", 1, 1, 3))
        self.assertEqual(self.doc(), [("1", "cấm đỗ"), ("2", "cấm dừng"), ("3", "cấm đỗ")])

    def test_cot_khac_moi_file_thi_dung_va_khong_doi_gi(self):
        with self.assertRaisesRegex(SystemExit, "cột"):
            self.them("nhom,loai", "a,b")
        self.assertEqual(len(self.doc()), 2)

    def test_thieu_toa_do_hoac_ma_thi_dung(self):
        for dong in ("biển,cấm đỗ,,106,3", "biển,cấm đỗ,21,106,"):
            with self.assertRaisesRegex(SystemExit, "dòng 2"):
                self.them(DAU, dong)


class NguonOThuMucKhac(unittest.TestCase):
    def test_doc_diem_tu_thu_muc_duoc_chi(self):
        with tempfile.TemporaryDirectory() as t:
            for ten, cot, dong in (("toc-do-va-camera.csv.gz", "nhom,loai,gia_tri,tin,lat,lon,huong,duong,ngay_dau,ngay,ma,anh", ("biển,giới hạn tốc độ,50,máy lọc,21,105,90,,,2025-01-01,1,1", "biển,đọc nhầm,,,21,105,,,,,2,2")),
                                   ("bien-den-vach.csv.gz", "nhom,loai,tin,lat,lon,huong,duong,ghi_chu,ngay_dau,ngay,ma,anh,bien_phu", ("Đèn giao thông,đèn giao thông,cao,21,105,,,,,2025-01-01,3,,",))):
                with gzip.open(Path(t) / ten, "wt", encoding="utf-8") as f:
                    f.write("\n".join((cot, *dong)) + "\n")
            r = xuat.doc_anh(Path(t))
        self.assertEqual({k: [d["ma"] for d in v] for k, v in r.items() if v}, {"biển": ["1"], "đèn": ["3"]})

    def test_nguon_nam_trong_repo_cong_khai_thi_dung(self):
        import subprocess
        s = Path(them.__file__)
        with tempfile.TemporaryDirectory() as t:
            (Path(t) / "tools/gnavtools").mkdir(parents=True)
            r = subprocess.run([sys.executable, "-B", str(s), "a.csv", str(Path(t) / "nguon")], capture_output=True, text=True)
        self.assertEqual((r.returncode, "gnavigator" in r.stderr), (1, True))


class KhongRoiDiem(unittest.TestCase):
    def test_du_thi_qua_thieu_thi_dung(self):
        bd = {"biển": [osm("cấm rẽ trái", 0)], "đèn": [osm("đèn giao thông", 0, "đèn")], "camera": []}
        a = {"biển": [anh("cấm rẽ trái", 5)], "đèn": [anh("đèn giao thông", 9)], "camera": [anh("camera cầu", 0, "camera")]}
        bien, den, cam = gop.gop_bien(bd["biển"], a["biển"]), gop.gop_den(bd["đèn"], a["đèn"]), gop.gop_camera([], a["camera"])
        self.assertIn("biển: vào 2, ra 1, ghép 1", xuat.dem_lai(bd, a, bien, den, cam))
        for thieu in ((bien[1:], den, cam), (bien, [], cam), (bien, den, [])):
            with self.assertRaisesRegex(SystemExit, "rơi"):
                xuat.dem_lai(bd, a, *thieu)


if __name__ == "__main__":
    unittest.main()
