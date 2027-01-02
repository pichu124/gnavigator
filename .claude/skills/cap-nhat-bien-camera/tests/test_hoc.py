"""Kiểm tra phần gom ảnh máy đọc sai để dạy lại (không gọi mạng, không cần mô hình)."""
import json
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
import hoc as h  # noqa: E402


class Hoc(unittest.TestCase):
    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.kho, self.tam = Path(t.name) / "kho", Path(t.name) / "tam"
        (self.kho / "nhan").mkdir(parents=True)
        (self.tam / "anh").mkdir(parents=True)
        self.viet(self.kho / "nhan/ten.json", {"cu": "trẻ em", "x": "hạn chế tải trọng", "y": "tốc độ 50"})

    def viet(self, p, d):
        p.write_text(json.dumps(d, ensure_ascii=False))

    def doc(self, *dong):
        """(mã, tên máy đọc, điểm[, cỡ])"""
        (self.tam / "doc.jsonl").write_text("".join(
            json.dumps({"id": i, "anh": "a", "ten": t, "diem": d, "w": (c or [40])[0], "h": (c or [40])[0]}) + "\n" for i, t, d, *c in dong))
        for i, *_ in dong:
            (self.tam / "anh" / f"{i}.jpg").touch()

    def test_lay_cho_may_sai_ca_khi_may_rat_chac(self):
        self.doc(("1", "tốc độ 50", .95), ("2", "trẻ em", .95), ("3", "trẻ em", .95))
        self.viet(self.tam / "danh-sach.json", [["1", "tốc độ 50"], ["2", "trẻ em"], ["3", "trẻ em"]])
        self.viet(self.tam / "soat.json", {"da_soat": 3, "bo": "2", "doi": {"hạn chế tải trọng": "0"}})
        self.assertEqual(h.chon(self.kho, self.tam), [("1", "hạn chế tải trọng", "tốc độ 50")])  # 2 đúng; 3 bị bỏ nên không biết là gì

    def test_mat_json_duoc_tinh_la_da_nhin(self):
        self.doc(("1", "tốc độ 80", .6), ("2", "tốc độ 60", .6))
        self.viet(self.tam / "mat.json", {"1": "tốc độ 60", "2": "tốc độ 60"})
        self.assertEqual(h.chon(self.kho, self.tam), [("1", "tốc độ 60", "tốc độ 80")])  # 2 máy đọc đúng, khỏi nhìn lại

    def test_luong_lu_bo_cai_da_co_nhan_cai_nho_va_xep_toc_do_truoc(self):
        self.doc(("1", "trẻ em", .5, 90), ("2", "tốc độ 50", .5), ("3", "trẻ em", .9), ("cu", "dốc", .5), ("4", "dốc", .5, 12), ("5", None, .5))
        self.assertEqual([x[0] for x in h.chon(self.kho, self.tam)], ["2", "1", "5"])
        with mock.patch.object(h, "TOI_DA", 1):
            self.assertEqual(h.chon(self.kho, self.tam), [("2", "tốc độ 50", "tốc độ 50")])

    def test_vat_camera_may_tu_choi_thi_hoi_co_phai_camera_khong(self):
        self.doc(("1", None, .5))
        (self.tam / "thay.jsonl").write_text(json.dumps({"id": "1", "object_value": "object--cctv-camera"}) + "\n")
        self.assertEqual(h.chon(self.kho, self.tam), [("1", h.KHONG_CAM, h.KHONG_CAM)])

    def test_cho_nguoi_dung_bao(self):
        f = self.tam / "bao.tsv"
        f.write_text("gnavigator-bao\t1\tluc\tloai\tlat\tlon\n2027-01-02T00:00:00Z\tWRONG_LIMIT\t21.0\t105.8\t\t40\t50\t\n")
        bien = [{"ma": str(k), "loai": "giới hạn tốc độ", "gia_tri": "50", "lat": str(21 + k * .0004), "lon": "105.8"} for k in (1, 9)]
        with mock.patch.object(h.Q, "doc_nguon", return_value=([], bien)):
            self.assertEqual(h.chon(self.kho, self.tam, f), [("1", "tốc độ 50", "người dùng báo")])
            f.write_text("không phải")
            self.assertRaises(SystemExit, h.chon, self.kho, self.tam, f)

    def test_ghi_dung_bo_va_chan_ten_go_sai(self):
        self.viet(self.tam / "danh-sach-hoc.json", [["1", "tốc độ 50", "khác"], ["2", "camera cầu", "camera cầu"], ["3", "trẻ em", "dốc"]])
        self.assertRaises(SystemExit, h.nhan_moi, self.kho, self.tam)  # chưa nhìn
        self.viet(self.tam / "hoc.json", {"da_soat": 3, "bo": "2", "doi": {"không phải camera": "1"}})
        self.assertEqual(h.nhan_moi(self.kho, self.tam), {"ten": {"1": "tốc độ 50"}, "camera": {"2": "không phải"}})
        self.viet(self.tam / "hoc.json", {"da_soat": 3, "doi": {"tre em": "0"}})
        self.assertRaises(SystemExit, h.nhan_moi, self.kho, self.tam)

    def test_kho_ghi_sai_thi_sua_luon(self):
        cot = dict(nhom="biển", gia_tri="", lat="21.0", lon="105.8", tin="chưa chắc")
        bien = [dict(cot, ma="1", loai="trẻ em"), dict(cot, ma="2", loai="hạn chế tải trọng", lat="22.0"), dict(cot, ma="3", loai="dốc")]
        tocdo = [dict(cot, ma="4", loai="giới hạn tốc độ", gia_tri="30"), dict(cot, ma="5", loai="camera cầu", nhom="camera")]
        (self.kho / "ban-do-giao-thong/da-quet").mkdir(parents=True)
        nhan = {"ten": {"1": "dốc", "3": "dốc", "4": "hạn chế tải trọng", "9": "dốc"}, "camera": {"5": "không phải"}}
        bien[2]["lat"] = "23.0"
        with mock.patch.object(h.Q, "doc_nguon", return_value=(bien, tocdo)):
            self.assertEqual(h.sua_kho(self.kho, self.tam, nhan), 3)
        self.assertEqual([d.split(",")[-1] for d in (self.tam / "hoc-bien.csv").read_text().splitlines()[1:]], ["dốc", "hạn chế tải trọng"])
        self.assertEqual((self.tam / "hoc-xoa.txt").read_text().split(), ["4", "5"])
        self.assertEqual(h.Q.mat_bo(self.kho), {("4", "tốc độ 30"), ("5", "camera cầu")})

    def test_chi_day_khi_du_nhan_moi(self):
        self.viet(self.kho / "chat-luong.json", {"ten": {"nhan_doi_sau_do": 49}, "ten2": {"nhan_doi_sau_do": 50}, "camera": {}, "kdc": {"nhan_doi_sau_do": 99}})
        self.assertEqual(h.can_day(self.kho), ["ten2"])


if __name__ == "__main__":
    unittest.main()
