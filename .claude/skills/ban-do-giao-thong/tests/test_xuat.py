"""Kiểm tra độ chắc, khớp biển với đường và danh sách đường cần xem."""
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from test_gop import M, anh, osm  # noqa: E402

import duong  # noqa: E402
import gop  # noqa: E402
import xuat  # noqa: E402


class DoChac(unittest.TestCase):
    def test_camera_nao_cung_co_do_chac(self):
        cong_bo = dict(nhom="camera", tin=3, nguon="Công an")
        may = lambda m, l="cầu": anh("camera " + l, m, "camera", tin="đã soát bằng mắt")
        for chinh, tb, mong in (([osm("phạt nguội", 0, **cong_bo)], [may(5)], "hai nơi cùng ghi, đã xem ảnh"),
                                ([osm("phạt nguội", 0, **cong_bo)], [], "đã công bố, chưa thấy trong ảnh"),
                                ([osm("phạt nguội", 0, "camera", tin=1, nguon="Công an")], [], "chưa chắc"),
                                ([osm("giao thông", 0, "camera")], [], "có trên bản đồ, chưa thấy trong ảnh"),
                                ([], [may(0)], "đã xem ảnh"), ([], [may(0, "chưa rõ kiểu")], "chưa chắc")):
            self.assertEqual([xuat.do_chac_camera(c) for c in gop.gop_camera(chinh, tb)], [mong])

    def test_ghi_chu_khong_mang_ma_cua_ban_do(self):
        o = osm("cấm đi ngược chiều", 0, ghi_chu="VN:102"), osm("chưa rõ loại", 500, ghi_chu="Đi chậm"), osm("camera", 900, ghi_chu="đo dọc đường trên OSM")
        self.assertEqual([xuat.sach_ghi_chu(d) for d in o], ["", "Đi chậm", "đo dọc đường trên bản đồ"])


class KhopBien(unittest.TestCase):
    def setUp(self):
        # đường chạy về phía bắc, xuôi 50 ngược 60; một ngõ nhỏ song song cách 10 m
        self.ds = [duong.Duong("Phố Lớn", 0, 4, 50, 60, duong.OSM_GHI, [(105800000, 21000000), (105800000, 21002000)]),
                   duong.Duong("Ngõ Nhỏ", 0, 12, 30, 30, duong.OSM_GHI, [(105800100, 21000000), (105800100, 21002000)])]
        self.tim = duong.TimDuong(self.ds)

    def test_lay_so_cua_dung_chieu_va_uu_tien_duong_chinh(self):
        for huong, mong in ((180, 50), (0, 60)):  # biển quay mặt về nam thì người đi lên bắc nhìn thấy
            w, v = duong.khop_bien(self.tim, 105.80006, 21.001, huong)
            self.assertEqual((w.ten, v), ("Phố Lớn", mong))

    def test_xa_duong_thi_khong_khop(self):
        self.assertEqual(duong.khop_bien(self.tim, 105.81, 21.001, 0), (None, None))


class CanXem(unittest.TestCase):
    def test_can_hai_cho_cam_bien_khac_nhau(self):
        def b(m, **k):
            return {**dict(tin="đã soát bằng mắt", duong="Phố A", gia_tri=40, cap=4, duong_ghi=None, ngay="2025-01-01", lat=21 + m * M, lon=105.8), **k}
        self.assertEqual(xuat.duong_can_xem([b(0), b(10)]), [])
        self.assertEqual(xuat.duong_can_xem([b(0, duong_ghi=40), b(300, duong_ghi=40)]), [])
        self.assertEqual([x[:4] for x in xuat.duong_can_xem([b(0), b(300)])], [("Phố A", 40, None, 2)])


if __name__ == "__main__":
    unittest.main()
