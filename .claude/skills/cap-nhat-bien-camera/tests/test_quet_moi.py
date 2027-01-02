"""Kiểm tra phần chọn và ghi của lần quét hằng tuần (không gọi mạng, không cần mô hình)."""
import base64
import csv
import gzip
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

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

    def test_so_gop_so_kieu_cu_va_nho_ngay_thay(self):
        with tempfile.TemporaryDirectory() as t:
            (Path(t) / "ban-do-giao-thong/da-quet").mkdir(parents=True)
            with gzip.open(Path(t) / "ban-do-giao-thong/da-quet/2026-01-01.txt.gz", "wt") as f:
                f.write("1\n2\n")
            q.ghi_so(t, {"2": "2026-05-01", "3": "2026-05-02"})
            q.ghi_so(t, {"4": "2026-06-01"})
            self.assertEqual(q.so_da_xem(t), {"1": "", "2": "2026-05-01", "3": "2026-05-02", "4": "2026-06-01"})
            self.assertEqual([f.name for f in (Path(t) / "ban-do-giao-thong/da-quet").iterdir()], ["vat.csv.gz"])

    def test_khung_doc_hinh_vuong(self):
        zz = lambda n: (n << 1) ^ (n >> 31)  # noqa: E731
        geo = bytes([9, zz(10), zz(20), 26, zz(30), 0, 0, zz(40), zz(-30), 0, 15])
        vat = bytes([0x22, len(geo)]) + geo
        lop = bytes([0x12, len(vat)]) + vat + bytes([0x28, 100])
        self.assertEqual(q.khung(base64.b64encode(bytes([0x1A, len(lop)]) + lop)), [.1, .2, .4, .6])


COT = ["ma", "loai", "nhom", "gia_tri", "lat", "lon", "huong", "tin", "ngay", "anh"]


class AnhMoiAnhCu(unittest.TestCase):
    """Kho có biển 1 (máy nhận), 2 (mắt đã xem), 5 (tốc độ, máy nhận); vật 3 từng bị loại; 4 chưa từng xem."""

    def setUp(self):
        d = tempfile.TemporaryDirectory()
        self.addCleanup(d.cleanup)
        self.kho, self.tam = Path(d.name) / "kho", Path(d.name) / "tam"
        (self.kho / "ban-do-giao-thong/nguon").mkdir(parents=True)
        self.tam.mkdir()
        self.bien = [dict.fromkeys(COT, "") | dict(ma=m, loai=t, nhom="n", lat=a, lon="105.8", tin=c) for m, t, a, c in (
            ("1", "cấm rẽ trái", "21.0", "cao"), ("2", "cấm rẽ trái", "21.01", "mắt"), ("9", "trẻ em", "21.02", "mắt"))]
        self.tocdo = [dict.fromkeys(COT, "") | dict(ma="5", loai="giới hạn tốc độ", nhom="biển", gia_tri="50", lat="21.03", lon="105.8", tin="máy lọc")]
        for f, r in (("bien-den-vach", self.bien), ("toc-do-va-camera", self.tocdo)):
            with gzip.open(self.kho / f"ban-do-giao-thong/nguon/{f}.csv.gz", "wt", newline="") as t:
                w = csv.DictWriter(t, COT)
                w.writeheader()
                w.writerows(r)
        self.may("m1")
        q.ghi_moc(self.kho, mo_hinh="m1")
        q.ghi_so(self.kho, {"3": "2026-05-01"})
        self.thay(ba="2026-05-01")
        for k, p in (("ten_goc", mock.patch.object(q, "ten_goc", return_value=lambda v: (v != "ghế", None))),
                     ("loai", mock.patch("tim_go.loai_app", return_value=lambda t: True))):
            p.start()
            self.addCleanup(p.stop)

    def may(self, ban):
        (self.kho / "nhat-ky.json").write_text(json.dumps([{"phien_ban": ban}]))

    def thay(self, ba):
        ngay = {"3": ba, "4": "2023-01-01"}
        (self.tam / "thay.jsonl").write_text("".join(json.dumps(
            {"id": i, "object_value": "ghế" if i == "6" else "biển", "last_seen_at": ngay.get(i, "2026-05-01") + "T00",
             "geometry": {"coordinates": [105.8, 21.5]}}) + "\n" for i in "123456"))

    def test_hang_thang_chi_doc_thu_chua_xem_ke_ca_anh_chup_lau_moi_dang(self):
        self.assertEqual(set(q.can_xem(self.kho, self.tam)), {"4"})
        self.assertEqual(q.can_lai(self.kho, self.tam, None), {})

    def test_vat_tung_bi_loai_ma_co_anh_moi_thi_doc_lai(self):
        self.thay(ba="2026-07-01")
        self.assertEqual(set(q.can_xem(self.kho, self.tam)), {"3", "4"})

    def test_bo_nhan_dang_moi_thi_doc_lai_anh_cu_tru_cai_mat_da_xem(self):
        self.may("m2")
        lai = q.can_lai(self.kho, self.tam, None)
        self.assertEqual({i: v.get("cu") for i, v in lai.items()}, {"1": "cấm rẽ trái", "3": None, "5": "tốc độ 50"})

    def test_phien_ban_chi_sua_nhan_thi_khong_doc_lai(self):
        nk = [{"phien_ban": "m0"}, {"phien_ban": "m1", "mo_hinh": "a"}, {"phien_ban": "m2", "mo_hinh": "a"}]
        (self.kho / "nhat-ky.json").write_text(json.dumps(nk))
        self.assertEqual(q.phien_ban(self.kho), "m1")
        self.assertEqual(q.can_lai(self.kho, self.tam, None), {})
        (self.kho / "nhat-ky.json").write_text(json.dumps([*nk, {"phien_ban": "m3", "mo_hinh": "b"}]))
        self.assertEqual(q.phien_ban(self.kho), "m3")

    def test_anh_goc_chi_cho_vat_moi_va_bien_dang_co(self):
        self.assertEqual(q.anh_net({"4": {}}, {"1": {"cu": "dốc"}, "3": {}}), {"1", "4"})

    def doc_lai(self, **ten):
        self.may("m2")
        (self.tam / "doc.jsonl").write_text("".join(json.dumps(dict(id=i[1:], ten=t, diem=.95, anh="a")) + "\n" for i, t in ten.items()))

    def test_thu_mat_da_bo_khong_hien_lai_tru_khi_co_anh_moi(self):
        self.doc_lai(_3="trẻ em")
        self.assertEqual([x[2] for x in q.chon(self.kho, self.tam, None)], ["trẻ em"])
        (self.kho / "ban-do-giao-thong/da-quet/mat-bo.csv").write_text("3,trẻ em\n")
        self.assertEqual(q.chon(self.kho, self.tam, None), [])
        self.thay(ba="2026-07-01")
        self.assertEqual(len(q.chon(self.kho, self.tam, None)), 1)

    def nham(self, soat, **ten):
        self.doc_lai(**ten)
        c = q.chon_nham(self.kho, self.tam, None)
        (self.tam / "danh-sach-nham.json").write_text(json.dumps([[v["id"], v["cu"], t] for v, _, t in c]))
        (self.tam / "soat-nham.json").write_text(json.dumps(soat))
        return q.ghi_nham(self.tam, self.bien, self.tocdo, c)

    def test_nhin_lai_bien_da_co(self):
        a, b, xoa = self.nham({"da_soat": 2, "bo": "1"}, _1="trẻ em", _5=None)  # 1: tên cũ đúng; 5: không phải biển
        self.assertEqual(([(r["ma"], r["loai"], r["tin"]) for r in a], b, xoa), ([("1", "cấm rẽ trái", "mắt")], [], {"5"}))
        a, b, xoa = self.nham({"da_soat": 2, "doi": {"trẻ em": "0 1"}}, _1="trẻ em", _5="trẻ em")
        self.assertEqual(([(r["ma"], r["loai"]) for r in a], b, xoa), ([("1", "trẻ em"), ("5", "trẻ em")], [], {"5"}))
        self.assertEqual(self.nham({"da_soat": 0}, _1="cấm rẽ trái"), ([], [], set()))


if __name__ == "__main__":
    unittest.main()
