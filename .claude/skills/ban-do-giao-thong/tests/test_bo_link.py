"""Bản gọn: hết link ảnh, mọi thứ khác còn nguyên."""
import json
import sqlite3
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "scripts"))
import bo_link  # noqa: E402

try:
    import xlsxwriter
except ImportError:
    xlsxwriter = None
ANH = "https://www.mapillary.com/app/?pKey=123"
OSM = "https://www.openstreetmap.org/edit?editor=id#map=19/21.0/105.8"


class BoLink(unittest.TestCase):
    def setUp(self):
        t = tempfile.TemporaryDirectory()
        self.addCleanup(t.cleanup)
        self.t = Path(t.name)

    def test_trang(self):
        mau = (Path(bo_link.__file__).parent / "trang.html").read_text(encoding="utf-8")
        d = {"l": [], "p": [[0, 50, 105.8, 21, 0, 0, 0, 0, 1, "3f", 1]], "g": [{"n": "x", "p": [1, 2], "i": "3f,"}], "t": ["", "làn, cần mở ảnh xem."]}
        ra = bo_link.gon_trang(mau.replace("/*DATA*/", json.dumps(d, separators=(",", ":"))))
        self.assertNotIn("mapillary", ra.lower())
        self.assertIn("openstreetmap.org/edit", ra)
        self.assertEqual(bo_link.tach_trang(ra)[1], {"l": [], "p": [[0, 50, 105.8, 21, 0, 0, 0, 0, 1, "", 1]], "g": [{"n": "x", "p": [1, 2], "i": ""}], "t": ["", "làn, cần kiểm tra lại."]})

    def test_sqlite(self):
        db = sqlite3.connect(self.t / "a")
        for b in ("diem", "camera"):
            db.execute(f"create table {b} (loai, lat, xem_anh)")
            db.execute(f"insert into {b} values ('cấm đỗ', 21.5, ?)", (ANH,))
        db.commit()
        db.close()
        bo_link.gon_sqlite(self.t / "a", self.t / "b")
        db = sqlite3.connect(self.t / "b")
        self.assertEqual(db.execute("select * from diem").fetchall(), [("cấm đỗ", 21.5)])
        db.close()
        self.assertEqual((bo_link.con_sot(self.t / "a"), bo_link.con_sot(self.t / "b")), (4, 0))

    @unittest.skipUnless(xlsxwriter, "cần xlsxwriter")
    def test_xlsx_cot_anh_o_cuoi_hoac_ke_cuoi(self):
        wb = xlsxwriter.Workbook(self.t / "a.xlsx", {"strings_to_urls": False})
        for ten, cot in (("Cuối", ["Loại", "Ảnh"]), ("Kế cuối", ["Loại", "Ảnh", "Sửa"])):
            w = wb.add_worksheet(ten)
            for c, v in enumerate(cot):
                w.write(0, c, v)
                w.set_column(c, c, 10 + c)
            w.write(1, 0, 60)
            w.write_url(1, 1, ANH, None, "mở ảnh")
            if len(cot) > 2:
                w.write_url(1, 2, OSM, None, "sửa bản đồ")
            w.autofilter(0, 0, 1, len(cot) - 1)
        wb.close()
        bo_link.gon_xlsx(self.t / "a.xlsx", self.t / "b.xlsx")
        self.assertEqual(bo_link.con_sot(self.t / "b.xlsx"), 0)
        with zipfile.ZipFile(self.t / "b.xlsx") as z:
            x, y = (z.read(f"xl/worksheets/sheet{i}.xml").decode() for i in (1, 2))
            self.assertIn("openstreetmap", z.read("xl/worksheets/_rels/sheet2.xml.rels").decode())
            self.assertNotIn("xl/worksheets/_rels/sheet1.xml.rels", z.namelist())
        self.assertEqual([o[:2] for o in bo_link._o(x)], [("A", "1"), ("A", "2")])
        self.assertEqual([o[:2] for o in bo_link._o(y)], [("A", "1"), ("B", "1"), ("A", "2"), ("B", "2")])
        self.assertIn('<hyperlink ref="B2"', y)
        self.assertIn('<autoFilter ref="A1:B2"', y)


if __name__ == "__main__":
    unittest.main()
