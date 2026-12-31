"""Kiểm tra cách gộp bằng điểm tự đặt. Chạy trong thư mục skill: python -m unittest discover -s tests"""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "scripts"))
import gop  # noqa: E402

M = 1 / 111320  # một mét theo vĩ độ


def osm(loai, m, nhom="biển", gia_tri=None, tin=2, nguon="OpenStreetMap", ghi_chu="", duong=""):
    return dict(nhom=nhom, loai=loai, gia_tri=gia_tri, lat=21 + m * M, lon=105.8, huong=None, duong=duong, nguon=nguon, ngay="2026-01-02", tin_cay=tin, ma=f"node/{m}", ghi_chu=ghi_chu)


def anh(loai, m, nhom="Cấm rẽ, một chiều", gia_tri=None, tin="cao", so="7", ngay="2025-03-04", duong=""):
    return dict(nhom=nhom, loai=loai, gia_tri=gia_tri, lat=21 + m * M, lon=105.8, huong=None, duong=duong, tin=tin, ngay=ngay, ghi_chu="", bien_phu="", anh=so, ma=so)


class Bien(unittest.TestCase):
    def test_cung_bien_o_hai_nguon_thanh_mot(self):
        r = gop.gop_bien([osm("cấm rẽ trái", 0)], [anh("cấm rẽ trái", 25)])
        self.assertEqual([(x["hai_noi"], x["anh"]) for x in r], [(True, "7")])

    def test_khac_loai_hoac_khac_so_hoac_xa_thi_giu_ca_hai(self):
        for a, b in ((osm("cấm rẽ trái", 0), anh("cấm rẽ phải", 5)), (osm("cấm rẽ trái", 0), anh("cấm rẽ trái", 80)),
                     (osm("giới hạn tốc độ", 0, gia_tri=50), anh("giới hạn tốc độ", 5, gia_tri=60))):
            self.assertEqual([x["hai_noi"] for x in gop.gop_bien([a], [b])], [False, False])

    def test_mot_bien_osm_chi_nhan_mot_bien_gan_nhat(self):
        r = gop.gop_bien([osm("cấm rẽ trái", 0)], [anh("cấm rẽ trái", 20, so="xa"), anh("cấm rẽ trái", 5, so="gần")])
        self.assertEqual(sorted((x["hai_noi"], x["anh"]) for x in r), [(False, "xa"), (True, "gần")])

    def test_ten_goi_khac_nhau_cua_cung_mot_bien(self):
        r = gop.gop_bien([osm("bắt đầu khu đông dân cư", 0)], [anh("khu đông dân cư", 5, nhom="Hiệu lệnh, chỉ dẫn")])
        self.assertEqual([(x["loai"], x["lop"]) for x in r], [("khu đông dân cư", "Khu đông dân cư")])


class Den(unittest.TestCase):
    def test_nhieu_cot_den_cua_mot_nga_tu_thanh_mot_cho(self):
        r = gop.gop_den([osm("đèn giao thông", 0, "đèn"), osm("đèn giao thông", 30, "đèn")], [anh("đèn giao thông", 15, "Đèn giao thông"), anh("đèn giao thông", 300, "Đèn giao thông")])
        self.assertEqual([(x["hai_noi"], x["so_cot"]) for x in r], [(True, 3), (False, 1)])


class Camera(unittest.TestCase):
    def cho(self, chinh, *thiet_bi):
        return gop.gop_camera(chinh, [anh("camera " + l, m, "camera") for l, m in thiet_bi])

    def test_cho_cong_bo_nhan_camera_thay_trong_anh(self):
        r = self.cho([osm("phạt nguội", 0, "camera", tin=3, nguon="Công an TP Hà Nội", duong="Phố A - Phố B")], ("hộp trên cần vươn", 40), ("cầu", 10), ("cầu", 50))
        self.assertEqual(len(r), 1)
        self.assertEqual((r[0]["loai"], r[0]["thay_trong_anh"], r[0]["duong"]), ("phạt nguội đã công bố", "1 hộp trên cần vươn, 2 cầu", "Phố A - Phố B"))
        self.assertTrue(r[0]["hai_noi"])

    def test_cho_cong_bo_chua_thay_trong_anh(self):
        r = self.cho([osm("phạt nguội", 0, "camera", tin=3, nguon="Công an")], ("cầu", 200))
        self.assertEqual([(x["loai"], x["thay_trong_anh"]) for x in r], [("phạt nguội đã công bố", ""), ("chưa có trong danh sách phạt nguội", "1 cầu")])

    def test_du_kien_va_osm_ghi_thi_khong_goi_la_cong_bo(self):
        r = self.cho([osm("phạt nguội", 0, "camera", tin=1, nguon="Công an", ghi_chu="dự kiến"), osm("đo tốc độ", 500, "camera")])
        self.assertEqual({x["loai"] for x in r}, {"phạt nguội dự kiến hoặc chưa chắc", "chưa có trong danh sách phạt nguội"})

    def test_osm_ghi_trung_cho_cong_bo_thi_chi_con_mot(self):
        r = self.cho([osm("camera giám sát", 20, "camera"), osm("phạt nguội", 0, "camera", tin=3, nguon="Công an")])
        self.assertEqual([(x["loai"], x["hai_noi"]) for x in r], [("phạt nguội đã công bố", True)])

    def test_chi_co_anh_mo_thi_noi_ro(self):
        self.assertEqual([x["loai"] for x in self.cho([], ("chưa rõ kiểu", 0))], ["ảnh mờ, có thể không phải camera"])

    def test_camera_canh_nhau_thanh_mot_cho_uu_tien_hop_tren_can(self):
        r = self.cho([], ("cầu", 0), ("hộp trên cần vươn", 30), ("cầu", 58))
        self.assertEqual([(x["thay_trong_anh"], x["kieu"]) for x in r], [("1 hộp trên cần vươn, 2 cầu", "hộp trên cần vươn")])


class An_toan(unittest.TestCase):
    def test_diem_da_gop_khong_mang_ten_nguon(self):
        r = gop.gop_bien([osm("cấm rẽ trái", 0)], [anh("cấm rẽ trái", 90)]) + gop.gop_den([osm("đèn giao thông", 0, "đèn")], [])
        r += gop.gop_camera([osm("phạt nguội", 0, "camera", tin=3, nguon="Công an")], [anh("camera cầu", 5, "camera")])
        self.assertFalse([k for x in r for k in ("nguon", "ma", "ma_osm") if k in x])

    def test_khong_ghi_vao_repo_cua_app(self):
        import tempfile
        with tempfile.TemporaryDirectory() as t:
            (Path(t) / "tools/gnavtools").mkdir(parents=True)
            (Path(t) / "ra").mkdir()
            with self.assertRaisesRegex(SystemExit, "gnavigator"):
                gop.ngoai_app(Path(t) / "ra")


if __name__ == "__main__":
    unittest.main()
