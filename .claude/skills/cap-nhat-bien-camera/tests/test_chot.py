"""Lệnh chốt phải từ chối khi thiếu bất cứ phần nào, mới hay cũ."""
import csv
import gzip
import json
import os
import sqlite3
import struct
import sys
import tempfile
import time
import unittest
from datetime import datetime, timezone
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
import chot as C  # noqa: E402

COT = ["ma", "loai", "nhom", "gia_tri", "lat", "lon", "huong", "ngay"]


def goi(bien, cam):
    return b"GNSG" + struct.pack(">HH", 1, 2) + b"ab" + struct.pack(">I", bien) + bytes(13 * bien) + struct.pack(">I", cam) + bytes(8 * cam) + struct.pack(">I", 0)


class Chot(unittest.TestCase):
    """Một biển cũ "1" đáng nghi, đã nhìn; một biển mới "2" đã vào kho."""

    def setUp(self):
        d = tempfile.TemporaryDirectory()
        self.addCleanup(d.cleanup)
        self.kho, self.tam, self.maps = (Path(d.name) / x for x in ("kho", "tam", "maps"))
        for p in (self.kho / "ban-do-giao-thong/nguon", self.kho / "ban-do-giao-thong/da-quet", self.tam, self.maps / "app", self.maps / "soat"):
            p.mkdir(parents=True)
        cu = dict(ma="1", loai="cấm rẽ trái", nhom="n", gia_tri="", lat="21.0", lon="105.8", huong="180", ngay="2024-01-01")
        moi = {**cu, "ma": "2", "lat": "21.01", "ngay": "2026-05-01"}
        self.csv(self.kho / "ban-do-giao-thong/nguon/bien-den-vach.csv.gz", [cu, moi])
        self.csv(self.kho / "ban-do-giao-thong/nguon/toc-do-va-camera.csv.gz", [])
        self.csv(self.tam / "bien.csv", [moi])
        self.csv(self.tam / "tocdo.csv", [])
        db = sqlite3.connect(self.maps / "app/maps.sqlite")
        db.executescript("""CREATE TABLE point (cell INTEGER); CREATE TABLE camera (cell INTEGER, lat REAL, lon REAL);
            CREATE TABLE kind (code TEXT, name_vi TEXT); CREATE TABLE point_full (lat REAL, lon REAL, name_vi TEXT);
            INSERT INTO point VALUES (210010580); INSERT INTO kind VALUES ('no_left_turn', 'cấm rẽ trái');
            INSERT INTO point_full VALUES (21.0, 105.8, 'cấm rẽ trái'), (21.01, 105.8, 'cấm rẽ trái');""")
        db.close()
        self.ghi("xong.jsonl", [2100, 10580])
        self.ghi("thay.jsonl", *({"id": i, "object_value": "object--bench", "last_seen_at": "2026-05-01T00", "first_seen_at": "2026-05-01T00",
                                  "geometry": {"coordinates": [105.8, 21.0001]}} for i in "ab"))
        luc = datetime(2026, 5, 1, tzinfo=timezone.utc).timestamp() * 1000
        self.anh = [["x", luc, "x", 15, 0, False], ["y", luc, "y", 15, 0, False]]
        self.ghi("nghi.jsonl", {"ma": "1", "loai": "cấm rẽ trái", "p": [21.0, 105.8], "cuoi": 1, "anh": self.anh})
        self.ghi("loc.jsonl", {"ma": "1", "con": False, "anh": self.anh})
        self.so = self.kho / C.T.SO_CHO_CU
        C.T.ghi_so(self.kho, self.tam, {"1"})
        self.may("m1")
        C.Q.ghi_moc(self.kho, mo_hinh="m1")
        (self.maps / "soat/da-go.csv").write_text("lat,lon,loai,den_ngay\n")
        for ten, tra in (("can_xem", {}),):
            p = mock.patch.object(C.Q, ten, return_value=tra)
            setattr(self, ten, p.start())
            self.addCleanup(p.stop)
        p = mock.patch.object(C, "dung_goi", return_value=(goi(5, 3), 0, 9))
        self.goi = p.start()
        self.addCleanup(p.stop)

    def may(self, ban):
        (self.kho / "nhat-ky.json").write_text(json.dumps([{"phien_ban": ban}]))

    def csv(self, f, dong):
        mo = gzip.open if f.suffix == ".gz" else open
        with mo(f, "wt", encoding="utf-8", newline="") as t:
            w = csv.DictWriter(t, COT)
            w.writeheader()
            w.writerows(dong)

    def ghi(self, ten, *dong):
        (self.tam / ten).write_text("".join(json.dumps(d) + "\n" for d in dong))

    def thieu(self, chu):
        loi = C.chot(self.kho, self.tam, self.maps, Path("roads.bin"))
        self.assertTrue(any(chu in x for x in loi), loi)
        self.assertFalse((self.kho / C.NHAT_KY).exists())

    def test_du_ca_hai_phan_thi_ghi_goi_va_nhat_ky(self):
        self.assertEqual(C.chot(self.kho, self.tam, self.maps, Path("roads.bin")), [])
        self.assertEqual(C.dem_goi((self.kho / C.GOI).read_bytes()), (5, 3))
        r, = csv.DictReader((self.kho / C.NHAT_KY).read_text().splitlines())
        self.assertEqual((r["cu_da_do"], r["cu_dang_nghi"], r["bien_moi"], r["goi_bien"]), ("2", "1", "1", "5"))

    def test_chua_quet_het_o(self):
        self.ghi("xong.jsonl")
        self.thieu("ô chưa quét xong")

    def test_lan_quet_cu(self):
        os.utime(self.tam / "xong.jsonl", (0, time.time() - C.CU_NHAT - 9))
        self.thieu("quá 7 ngày")

    def test_chua_soat_bien_moi(self):
        self.can_xem.return_value = dict.fromkeys(range(C.HONG_MOI + 1))
        self.thieu("chưa soát")

    def test_bien_moi_chua_vao_kho_hoac_chua_vao_ban_do(self):
        self.csv(self.tam / "bien.csv", [dict(ma="3", loai="cấm rẽ trái", lat="21.02", lon="105.8")])
        self.thieu("chưa vào kho")
        self.thieu("chưa có trong maps-collector")

    def test_bo_qua_bien_cu(self):
        self.ghi("nghi.jsonl")
        self.thieu("chưa hỏi ảnh mới")

    def test_chua_loc(self):
        self.so.unlink()
        self.ghi("loc.jsonl")
        self.thieu("chưa lọc")

    def test_bo_nhan_dang_moi_ma_chua_doc_lai_anh_cu(self):
        self.may("m2")
        self.thieu("chưa đọc lại ảnh cũ")

    def test_bien_nhan_nham_chua_xoa(self):
        (self.tam / "xoa.txt").write_text("1\n")
        self.thieu("chưa xoá")
        (self.tam / "xoa.txt").write_text("2\n")  # chuyển file: dòng mới đã vào, dòng cũ đã bỏ
        self.assertEqual(C.chot(self.kho, self.tam, self.maps, Path("roads.bin")), [])
        self.assertIn("ngay", C.Q.doc_moc(self.kho))

    def test_chua_nhin_bien_cu(self):
        self.so.unlink()
        self.thieu("chưa nhìn bằng mắt")

    def test_chua_xem_bien_toc_do(self):
        self.goi.return_value = goi(5, 3), 2, 9
        self.thieu("giới hạn tốc độ")

    def test_goi_hut_ma_khong_go(self):
        (self.kho / C.GOI).parent.mkdir(parents=True)
        (self.kho / C.GOI).write_bytes(goi(8, 3))
        self.thieu("tìm nguyên nhân")
        (self.maps / "soat/da-go.csv").write_text("lat,lon,loai,den_ngay\n1\n2\n")
        self.assertEqual(C.chot(self.kho, self.tam, self.maps, Path("roads.bin")), [])

    def test_gop_diem_trung_khong_phai_la_hut(self):
        (self.kho / C.GOI).parent.mkdir(parents=True)
        (self.kho / C.GOI).write_bytes(goi(6, 3))  # gói cũ chưa gộp có 9 điểm, gói mới 8 điểm gộp từ 9
        (self.kho / C.NHAT_KY).write_text("ngay,cu_da_do,cu_dang_nghi,khong_hoi_duoc,bien_moi,go_tong,goi_bien,goi_camera\n2026-12-31,1,1,0,1,0,6,3\n")
        self.assertEqual(C.chot(self.kho, self.tam, self.maps, Path("roads.bin")), [])
        d = list(csv.DictReader((self.kho / C.NHAT_KY).read_text().splitlines()))
        self.assertEqual([(r["goi_bien"], r["truoc_gop"]) for r in d], [("6", ""), ("5", "9")])
        self.goi.return_value = goi(5, 3), 0, 7  # lần sau hụt thật
        self.assertIn("tìm nguyên nhân", C.chot(self.kho, self.tam, self.maps, Path("roads.bin"))[0])


if __name__ == "__main__":
    unittest.main()
