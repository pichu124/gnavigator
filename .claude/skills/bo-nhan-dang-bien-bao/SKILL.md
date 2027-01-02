---
name: bo-nhan-dang-bien-bao
description: Use when làm bất cứ việc gì với bộ nhận dạng biển báo hoặc camera (sign/camera recognition models) của gnavigator - dạy lại, sửa hay thêm nhãn, đo độ đúng, chạy nhận dạng trên ảnh biển báo, tìm lại mô hình đã huấn luyện, hoặc vừa phát hiện biển bị đặt sai tên, đọc nhầm số, camera nhận nhầm.
---

# Bộ nhận dạng biển báo và camera

Mô hình, ảnh và nhãn (gọi là **gói**) nằm trong repo riêng tư `pichu124/traffic-sign-detector`. Repo gnavigator công khai, chỉ giữ công cụ và cách làm. Mỗi lần nhãn hoặc mô hình thay đổi thì lưu một phiên bản mới lên repo riêng tư: máy làm việc trên mây bị xoá sau mỗi phiên, bản chưa đẩy lên là bản mất.

## Ranh giới

Gói học từ ảnh Mapillary. Điều khoản của họ cấm dùng cho dẫn đường thời gian thực, và repo này công khai.

- Gói, ảnh, nhãn, mô hình và kết quả đọc từ ảnh Mapillary không vào repo gnavigator, `data/` hay `kho.py`. Kết quả đọc chỉ vào app qua gói nạp riêng (`gnavtools.goi`, chủ dự án quyết định 31/12/2026), không đóng vào APK.
- Sửa nhãn hoặc dạy lại thì commit vào **repo riêng tư**, trong gnavigator **không có gì để commit**. Chỉ commit vào gnavigator khi sửa chính công cụ hoặc skill.
- Để đọc biển cho dữ liệu đi kèm APK: chỉ chạy trên ảnh từ nguồn được phép (KartaView, Panoramax, ảnh tự chụp) và bằng bộ dạy từ những ảnh đó. Hiện có `doc-so-toc-do/num.0.pt` (đọc số tốc độ), không học từ Mapillary.

## Bắt đầu

1. Nối repo `pichu124/traffic-sign-detector` vào phiên bằng công cụ `add_repo` với `access: push`, rồi clone. Thư mục clone chính là `<gói>`. Đã clone từ trước thì `git pull` trước khi làm.
   Không nối được thì xin người dùng file `bo-nhan-dang-bien-bao-<phiên bản>.zip` mới nhất (mục Releases của repo đó), giải nén vào thư mục mới trong scratchpad.
2. `pip install torch opencv-python-headless numpy` trong một venv ở scratchpad.
3. `bo.py xem <gói>`: phiên bản, nhãn dùng được, độ đúng.

| Bộ | Nhãn |
|---|---|
| `ten` | tên biển tiếng Việt, và `khác` cho thứ không phải biển |
| `ten2` | DINOv2 đọc kèm `ten`, dùng chung nhãn và ảnh của `ten`; tên cuối là điểm trung bình hai bộ |
| `tocdo` | `đúng` (biển tốc độ thật), `tải trọng`, `biển khác`, `không rõ` |
| `camera` | `cầu`, `hộp trên cần`, `thân dài`, `không phải` (loa, đèn, pin mặt trời…), `không rõ` |
| `kdc` | khu đông dân cư: `1`, `0` |
| `bangcamera` | bảng báo có camera phạt: `1`, `0` |

## Khi có ảnh bị gọi sai

Xem **nhãn sai hay máy sai** trước: `bo.py soat <gói> <bộ> <scratchpad>/s.png --ma <mã>,<mã>` in nhãn đang lưu và tên máy gọi, kèm ảnh. Nhãn sai thì sửa nhãn. Nhãn đúng mà máy gọi sai thì mới cần dạy lại, và chỉ khi đủ nhiều (bước 4 ở dưới). Lệnh ra `0 ảnh` là mã đó mang nhãn `không rõ` hoặc không có trong gói: mở thẳng `nhan/<bộ>.json` và `anh-hoc/<bộ>/<mã>.jpg`.

Ảnh chưa có trong gói: cắt sát một biển rồi chạy `doan.py <bộ> <ảnh>` trong gói.

## Sửa và dạy lại

`bo.py` nằm trong `scripts/` của skill. Mọi file ra để ở scratchpad.

| Bước | Lệnh |
|---|---|
| 1. Tìm nhãn sai hàng loạt | `bo.py to <gói> <bộ> <scratchpad>/to.png`, mở **từng trang**, mỗi hàng phải đúng một loại biển |
| 2. Tìm nhãn sai lẻ | `bo.py soat <gói> <bộ> <scratchpad>/s.png`: ảnh máy gọi khác nhãn, có mã. Nhìn ảnh rồi mới sửa |
| 3. Sửa, thêm | `bo.py nhan <gói> <bộ> sua.json --anh <thư mục>` với `{"mã": "nhãn"}`, `null` để bỏ |
| 4. Dạy, nếu đáng | `bo.py day <gói> <bộ> <giây>`, chạy nền. Đáng dạy khi đổi từ khoảng 50 nhãn, hoặc có loại biển mới. `ten` khoảng 400 giây, `camera` khoảng 480 (học tiếp từ bộ đang có), bộ khác khoảng 75. `ten2` học tiếp, mỗi lượt gần 1 giây nên cần 1800 trở lên; lần đầu (học từ trọng số của Meta) mất 90 phút |
| 5. Ghi phiên bản | `bo.py goi <gói> --ghi-chu "đã đổi gì, vì sao"` |
| 6. Lưu | Xem mục dưới |

Chỉ sửa nhãn thì bỏ bước 4, vẫn làm bước 5 và 6.

**Lưu lên repo riêng tư**, làm trong thư mục gói:
1. `gh api repos/pichu124/traffic-sign-detector --jq .private` phải ra `true`. Ra `false` thì dừng, không đẩy, báo người dùng.
2. `git add -A`, commit, push. Đẩy lên nhánh nào cũng được: GitHub tự đóng zip, tạo Release `v<phiên bản>` và đưa `main` lên bản đó, mất khoảng một phút.
3. Kiểm tra `gh api repos/pichu124/traffic-sign-detector/releases/latest --jq .tag_name` đúng phiên bản vừa ghi rồi mới báo đã lưu. Nói phiên bản và độ đúng ghi trong `PHIEN-BAN.md`.
   Quá ba phút chưa thấy thì xem lần chạy mới nhất: `gh api "repos/pichu124/traffic-sign-detector/actions/runs?per_page=1"`. Lỗi "vẫn mang số…" là quên bước 5; cảnh báo "chưa đưa lên được" là `main` đã có thay đổi khác, gộp nhánh vào `main` rồi đẩy lại.

Không đẩy được thì đóng zip bằng `bo.py goi <gói> <scratchpad>/ra --ghi-chu "…"`, gửi file cho người dùng (SendUserFile) và nói rõ là **chưa lưu lên repo**.

Đổi nhãn của `ten` thì dạy `ten`, chưa bắt buộc dạy `ten2`: loại mới mà `ten2` chưa học thì máy chỉ nghe `ten`. Dạy `ten2` (khoảng một giờ) khi `hoc.py ghi` bảo đủ nhãn hoặc đổi cách đặt tên.

Dạy đều đặn trong lần quét hằng tuần thì thêm `--khong-kem`: bình thường `day` cho bộ mới kém tới 1%, tuần nào cũng vậy thì bộ nhận dạng tụt dần. Ảnh máy đọc sai do `hoc.py` của skill `cap-nhat-bien-camera` gom.

Sau bước 4:
- `CHƯA ĐỦ`: máy đang bận nên học được ít lượt. Tăng số giây, dạy lại.
- `GIỮ bộ cũ vì bộ mới kém hơn`: dạy lại một lần với số giây gấp ba; vẫn kém thì đóng gói với bộ cũ và nói rõ.
- `GIỮ bộ cũ: chưa có điểm công bằng`: đọc `dung_moi`; chấp nhận được thì chạy lại với `--thay`. Đó là trường hợp duy nhất dùng `--thay`.

## Hay sai

- **Tin tên loại của Mapillary.** Họ xếp biển Việt Nam theo biển nước khác: "cấm xe taxi" nằm trong loại "chở chất nổ", "cấm ô tô rẽ phải" nằm trong loại "cấm đỗ". Tên chỉ được dùng sau khi đã nhìn ảnh.
- **Số trên biển tròn đỏ.** "10t", "2,5t", "H30" là tải trọng, không phải tốc độ. Tốc độ ở Việt Nam tối đa 120.
- **Chạy riêng `ten`.** Viết mã đọc tên biển thì gọi `doan.nap_doc("ten")`, đừng gọi `nap` rồi `cham`: như vậy bỏ mất `ten2`, sai nhiều hơn khoảng một phần ba.
- **Báo độ đúng trên ảnh đã dạy.** Chỉ dùng số đo trên ảnh để riêng. `de_rieng()` chọn theo mã nên những ảnh đó không đổi qua các phiên bản.
- **Mẫu soát bị lệch.** Lấy ngẫu nhiên trong toàn bộ loại, đừng chỉ xem những cái đã có sẵn ảnh.
- **Ba loại giao nhau đặt tên theo hình vẽ, không theo nhánh ở bên nào:** nét đều nhau hình T, Y hay nhánh ngang là "ngã ba"; mũi tên đậm đi thẳng có nhánh nhỏ một bên là "giao với đường nhánh"; dấu cộng, hoặc mũi tên đậm có nhánh cắt cả hai bên, là "giao nhau (có loại đường ưu tiên)".
- **Đoán nhãn từ ảnh mờ.** Lấy thêm 2, 3 ảnh khác của cùng vật và một ảnh rộng thấy cả cột rồi mới đặt nhãn; vẫn không rõ thì ghi `không rõ`.
- **Đặt nhãn hàng loạt bị lệch ô.** Ghi nhãn theo số in dưới từng ảnh, không ghi thành một chuỗi chữ. Xong thì gom ảnh theo nhãn (`to`) và xem lại.
- **Camera.** Máy chỉ biết kiểu dáng, không biết camera có phạt hay không. Hay nhầm nhất là tấm pin mặt trời, đèn đường và loa.

Sửa công cụ thì sửa ở `scripts/` của skill này (bản trong gói được `goi` chép đè), rồi chạy `python -m unittest discover -s tests` trong thư mục skill (khoảng 15 giây).
