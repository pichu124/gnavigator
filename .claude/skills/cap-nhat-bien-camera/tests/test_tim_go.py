import csv
import json
import sys
import tempfile
import unittest
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
import tim_go as T  # noqa: E402

P = (21.0, 105.8)


def bac(m):
    return (P[0] + m / T.VI, P[1])


def anh(m, huong, gio=10, pano=False):
    """Ảnh chụp ở phía nam biển m mét."""
    luc = datetime(2026, 5, 1, gio - 7, tzinfo=timezone.utc).timestamp() * 1000
    y, x = bac(-m)
    return {"id": "a", "captured_at": luc, "sequence": "s", "geometry": {"coordinates": [x, y]}, "compass_angle": huong, "is_pano": pano}


class TimGo(unittest.TestCase):
    def nghi(self, *vat, them=()):
        b = {"ma": "1", "loai": "cấm rẽ trái", "p": P, "cuoi": 1000}
        return [x["ma"] for x in T.dang_nghi([b, *them], list(vat))]

    def test_nghi_khi_quanh_do_duoc_chup_lai(self):
        self.assertEqual(self.nghi((bac(10), 1200), (bac(20), 1300)), ["1"])
        self.assertEqual(self.nghi((bac(10), 1200)), [])
        self.assertEqual(self.nghi((bac(10), 1050), (bac(20), 1050)), [])
        self.assertEqual(self.nghi((bac(60), 1200), (bac(70), 1300)), [])

    def test_bien_cung_loai_thay_gan_day_thi_van_con(self):
        moi = {"ma": "2", "loai": "cấm rẽ trái", "p": bac(20), "cuoi": 1300}
        self.assertEqual(self.nghi((bac(10), 1200), (bac(20), 1300), them=[moi]), [])
        khac = {**moi, "loai": "đi chậm"}
        self.assertEqual(self.nghi((bac(10), 1200), (bac(20), 1300), them=[khac]), ["1"])

    def test_chi_nhan_anh_nhin_ro(self):
        self.assertEqual(T.nhin_ro(anh(15, 5), P, 180)[3:], (15, -5, False))
        self.assertIsNone(T.nhin_ro(anh(15, 40), P, 180))   # biển ngoài khung
        self.assertIsNone(T.nhin_ro(anh(40, 0), P, 180))    # xa
        self.assertIsNone(T.nhin_ro(anh(15, 0, gio=20), P, 180))  # tối
        self.assertIsNone(T.nhin_ro(anh(15, 0), P, 0))      # nhìn lưng biển
        self.assertEqual(T.nhin_ro(anh(15, 90, pano=True), P, None)[4], -90)

    def test_bien_con_trong_anh_moi(self):
        thuong, tron = ("a", 0, "s", 15, 10, False), ("a", 0, "s", 15, 90, True)
        bien = ("regulatory--stop--g1", (.6, .4, .65, .45))
        self.assertTrue(T.con_do("cấm rẽ trái", thuong, [bien]))
        self.assertFalse(T.con_do("cấm rẽ trái", thuong, [("object--cctv-camera", (.6, .4, .65, .45))]))
        self.assertTrue(T.con_do("camera cầu", thuong, [("object--cctv-camera", (.6, .4, .65, .45))]))
        self.assertFalse(T.con_do("cấm rẽ trái", tron, [bien]))  # toàn cảnh: biển phải ở quanh 0,75
        self.assertTrue(T.con_do("cấm rẽ trái", tron, [("warning--curve", (.74, .4, .76, .45))]))

    def xet(self, d, ma, *chuyen, con=False, loc=True):
        """Chỗ `ma` có ảnh rõ của các chuyến, đã lọc."""
        anh = [[c, 1777593600000, c, 15, 0, False] for c in chuyen]
        for ten, r in (("nghi", {"ma": ma, "loai": "đi chậm", "p": P, "cuoi": 1, "anh": anh}), ("loc", {"ma": ma, "con": con, "anh": anh})):
            if ten == "nghi" or loc:
                with open(d / f"{ten}.jsonl", "a") as f:
                    f.write(json.dumps(r) + "\n")

    def test_ghi_dung_neu_chua_nhin_het(self):
        with tempfile.TemporaryDirectory() as d:
            d = Path(d)
            (d / "soat").mkdir()
            luc = datetime(2026, 5, 1, tzinfo=timezone.utc).timestamp() * 1000
            self.xet(d, "1", "x", "y")
            self.xet(d, "2", "x", "y")
            (d / "go-ds.json").write_text(json.dumps([["1", "cấm rẽ trái", P, luc], ["2", "camera cầu", P, luc]]))
            (d / "go.json").write_text('{"da_soat": 1, "go": "1"}')
            with self.assertRaises(SystemExit):
                T.ghi(d, d, d)
            (d / "go.json").write_text('{"da_soat": 2, "go": "1"}')
            T.ghi(d, d, d)
            T.ghi(d, d, d)  # ghi lại không nhân đôi
            self.assertEqual(list(csv.reader((d / "soat/da-go.csv").read_text().splitlines()))[1:], [["21.0", "105.8", "camera cầu", "2026-05-01"]])
            self.assertEqual(T.so_cho_cu(d), {m: {T.bam("x"), T.bam("y")} for m in "12"})

    def test_muc_hong_anh_khong_tinh_la_da_nhin(self):
        with tempfile.TemporaryDirectory() as d:
            d = Path(d)
            (d / "soat").mkdir()
            self.xet(d, "1", "x", "y")
            (d / "go-ds.json").write_text(json.dumps([["1", "đi chậm", P, 0]]))
            (d / "go.json").write_text('{"da_soat": 1, "go": ""}')
            T.ghi(d, d, d)
            self.assertEqual(T.so_cho_cu(d), {})

    def test_lan_sau_chi_xet_cho_co_chuyen_moi(self):
        with tempfile.TemporaryDirectory() as d:
            d = Path(d)

            def lam(*chuyen, **k):
                for f in ("nghi.jsonl", "loc.jsonl"):
                    (d / f).unlink(missing_ok=True)
                self.xet(d, "1", *chuyen, **k)
                return len(T.can_nhin(d, d))
            self.assertEqual(lam("x"), 0)             # mới một chuyến: chưa đủ, vào sổ
            T.ghi_so(d, d)
            self.assertEqual(lam("x", "y"), 1)        # chuyến thứ hai: xem
            T.ghi_so(d, d)                            # chưa nhìn thì không vào sổ
            self.assertEqual(lam("x", "y"), 1)
            T.ghi_so(d, d, {"1"})
            self.assertEqual(lam("x", "y"), 0)
            self.assertEqual(lam("x", "y", "z"), 1)   # z chụp từ lâu mà nay mới đăng cũng là mới
            self.assertEqual(lam("x", "y", "z", con=True), 0)
            T.ghi_so(d, d)
            self.assertEqual(lam("x", "y", "z"), 0)
            lam("x", "t", loc=False)                  # chưa lọc xong thì không vào sổ
            T.ghi_so(d, d)
            self.assertEqual(lam("x", "t"), 1)


if __name__ == "__main__":
    unittest.main()
