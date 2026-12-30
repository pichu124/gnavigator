---
name: bo-nhan-dang-bien-bao
description: Use when làm bất cứ việc gì với bộ nhận dạng biển báo hoặc camera (sign/camera recognition models) của gnavigator - dạy lại, sửa hay thêm nhãn, đo độ đúng, chạy nhận dạng trên ảnh biển báo, tìm lại mô hình đã huấn luyện, hoặc vừa phát hiện biển bị đặt sai tên, đọc nhầm số, camera nhận nhầm.
---

# Bộ nhận dạng biển báo và camera

Mô hình, ảnh và nhãn nằm trong **một gói zip ngoài repo**. Repo chỉ giữ công cụ và cách làm. Mỗi lần nhãn hoặc mô hình thay đổi thì đóng một phiên bản mới và gửi file cho người dùng: máy làm việc trên mây bị xoá sau mỗi phiên, bản chưa gửi là bản mất.

## Ranh giới

Gói học từ ảnh Mapillary. Điều khoản của họ cấm dùng cho dẫn đường thời gian thực, và repo này công khai.

- Gói, ảnh, nhãn, mô hình và kết quả đọc từ ảnh Mapillary không vào repo, `data/`, `kho.py` hay app. Dùng để học và sửa OpenStreetMap.
- Sửa nhãn hoặc dạy lại thì **không có gì để commit**. Người dùng bảo "commit luôn" thì gửi file zip và nói lý do này. Chỉ commit khi sửa chính công cụ hoặc skill.
- Để đọc biển cho app: chỉ chạy trên ảnh từ nguồn được phép (KartaView, Panoramax, ảnh tự chụp) và bằng bộ dạy từ những ảnh đó. Hiện có `doc-so-toc-do/num.0.pt` (đọc số tốc độ), không học từ Mapillary.

## Bắt đầu

1. Tìm gói trong scratchpad (thư mục có `mo-hinh/`, `nhan/`, `anh-hoc/`). Không có thì xin người dùng gửi file `bo-nhan-dang-bien-bao-<phiên bản>.zip` mới nhất, giải nén vào thư mục mới trong scratchpad và giữ nguyên file zip làm bản lui: công cụ sửa thẳng vào thư mục. Báo `camera` hỏng hoặc `size mismatch` là gói đời trước, xin gói mới hơn.
2. `pip install torch opencv-python-headless numpy` trong một venv ở scratchpad.
3. `bo.py xem <gói>`: phiên bản, nhãn dùng được, độ đúng.

| Bộ | Nhãn |
|---|---|
| `ten` | tên biển tiếng Việt, và `khác` cho thứ không phải biển |
| `tocdo` | `đúng` (biển tốc độ thật), `tải trọng`, `biển khác`, `không rõ` |
| `camera` | `cầu`, `hộp trên cần`, `thân dài`, `không phải`, `không rõ` |
| `kdc` | khu đông dân cư: `1`, `0` |
| `bangcamera` | bảng báo có camera phạt: `1`, `0` |

## Khi có ảnh bị gọi sai

Xem **nhãn sai hay máy sai** trước: `bo.py soat <gói> <bộ> <scratchpad>/s.png --ma <mã>,<mã>` in nhãn đang lưu và tên máy gọi, kèm ảnh. Nhãn sai thì sửa nhãn. Nhãn đúng mà máy gọi sai thì mới cần dạy lại.

Ảnh chưa có trong gói: cắt sát một biển rồi chạy `doan.py <bộ> <ảnh>` trong gói.

## Sửa và dạy lại

`bo.py` nằm trong `scripts/` của skill. Mọi file ra để ở scratchpad.

| Bước | Lệnh |
|---|---|
| 1. Tìm nhãn sai hàng loạt | `bo.py to <gói> <bộ> <scratchpad>/to.png`, mở **từng trang**, mỗi hàng phải đúng một loại biển |
| 2. Tìm nhãn sai lẻ | `bo.py soat <gói> <bộ> <scratchpad>/s.png`: ảnh máy gọi khác nhãn, có mã. Nhìn ảnh rồi mới sửa |
| 3. Sửa, thêm | `bo.py nhan <gói> <bộ> sua.json --anh <thư mục>` với `{"mã": "nhãn"}`, `null` để bỏ |
| 4. Dạy, nếu đáng | `bo.py day <gói> <bộ> <giây>`, chạy nền. Đáng dạy khi đổi từ khoảng 50 nhãn, hoặc có loại biển mới. `ten` khoảng 400 giây, `camera` khoảng 480 (học tiếp từ bộ đang có), bộ khác khoảng 75 |
| 5. Đóng gói | `bo.py goi <gói> <thư mục ra> --ghi-chu "đã đổi gì, vì sao"` |
| 6. Gửi | Gửi file zip cho người dùng ngay (SendUserFile), nói phiên bản và độ đúng ghi trong `PHIEN-BAN.md` |

Chỉ sửa nhãn thì bỏ bước 4, vẫn làm bước 5 và 6.

Sau bước 4:
- `CHƯA ĐỦ`: máy đang bận nên học được ít lượt. Tăng số giây, dạy lại.
- `GIỮ bộ cũ vì bộ mới kém hơn`: dạy lại một lần với số giây gấp ba; vẫn kém thì đóng gói với bộ cũ và nói rõ.
- `GIỮ bộ cũ: chưa có điểm công bằng`: đọc `dung_moi`; chấp nhận được thì chạy lại với `--thay`. Đó là trường hợp duy nhất dùng `--thay`.

## Hay sai

- **Tin tên loại của Mapillary.** Họ xếp biển Việt Nam theo biển nước khác: "cấm xe taxi" nằm trong loại "chở chất nổ", "cấm ô tô rẽ phải" nằm trong loại "cấm đỗ". Tên chỉ được dùng sau khi đã nhìn ảnh.
- **Số trên biển tròn đỏ.** "10t", "2,5t", "H30" là tải trọng, không phải tốc độ. Tốc độ ở Việt Nam tối đa 120.
- **Báo độ đúng trên ảnh đã dạy.** Chỉ dùng số đo trên ảnh để riêng. `de_rieng()` chọn theo mã nên những ảnh đó không đổi qua các phiên bản.
- **Mẫu soát bị lệch.** Lấy ngẫu nhiên trong toàn bộ loại, đừng chỉ xem những cái đã có sẵn ảnh.
- **Đoán nhãn từ ảnh mờ.** Lấy thêm 2, 3 ảnh khác của cùng vật và một ảnh rộng thấy cả cột rồi mới đặt nhãn; vẫn không rõ thì ghi `không rõ`.
- **Đặt nhãn hàng loạt bị lệch ô.** Ghi nhãn theo số in dưới từng ảnh, không ghi thành một chuỗi chữ. Xong thì gom ảnh theo nhãn (`to`) và xem lại.
- **Camera.** Máy chỉ biết kiểu dáng, không biết camera có phạt hay không. Hay nhầm nhất là tấm pin mặt trời, đèn đường và loa.

Sửa công cụ thì chạy `python -m unittest discover -s tests` trong thư mục skill (khoảng 15 giây).
