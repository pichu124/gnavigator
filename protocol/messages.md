# Thông điệp điện thoại–đồng hồ

Phiên bản 1. Mỗi thông điệp là từ điển khoá ngắn, gửi qua Connect IQ Mobile SDK. Bảng tổng quát ở
[`docs/plan.md`](../docs/plan.md), mục "Giao thức điện thoại–đồng hồ". Trang này ghi các trường đã chốt.

Trường chung: `v` phiên bản giao thức (số), `k` loại thông điệp (chữ).

## `g` dẫn đường (điện thoại → đồng hồ)

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `m` | chữ 1 ký tự | kiểu bước: `S` đi thẳng, `L` rẽ trái, `R` rẽ phải, `U` quay đầu, `O` vòng xuyến, `M` nhập vào đường chính, `C` hai nhánh nhập làm một, `D` điểm đến, `?` không rõ |
| `d` | số | mét tới bước kế tiếp; `-1` khi đang tới |
| `n` | chữ | tên hiện trên đồng hồ: tên đường, hoặc đường đang hướng tới, hoặc điểm đến |
| `e` | số | giờ đến, tính bằng phút trong ngày (0–1439); có thể thiếu |
| `rm` | số | quãng còn lại (m); có thể thiếu |
| `rs` | số | thời gian còn lại (giây); có thể thiếu |

Ví dụ: `{"v":1,"k":"g","m":"R","d":250,"n":"Nguyễn Thị Minh Khai","e":458,"rm":4000,"rs":660}`

Phía điện thoại: `GuidanceMessage.build` (android/app, gói `gmaps`). Phía đồng hồ: `NavState.apply` (watch/source).

## `s` tốc độ (điện thoại → đồng hồ)

Chưa có phía điện thoại; đồng hồ đã đọc được (màn mẫu dùng các khoá này trong thông điệp `g` cho gọn).

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `lim` | số | giới hạn tốc độ (km/h); `0` = không rõ |
| `c` | số | độ tin cậy: `0` không rõ, `1` mặc định theo loại đường, `2` OSM hoặc Bình xác nhận |
| `o` | đúng/sai | đang vượt |
| `cam` | số | mét tới camera phía trước; `-1` = không có |

## `c` lệnh (điện thoại → đồng hồ)

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `x` | chữ | `end`: Google Maps đã tắt dẫn đường; đồng hồ hiện "Hết dẫn đường" cho tới thông điệp `g` kế tiếp |

## Cách gửi

Phía điện thoại (`link/Relay.kt`): bỏ thông điệp giống hệt cái vừa gửi trong 10 giây (quá 10 giây gửi lại để
đồng hồ biết điện thoại còn sống); mỗi lúc chỉ một thông điệp đang gửi, trong lúc chờ chỉ giữ cái mới nhất.
Khi Google Maps im lặng (đứng yên), điện thoại nhắc lại thông điệp `g` cuối sau mỗi 8 giây.
Phía đồng hồ: thông điệp đầu tiên chuyển màn từ dữ liệu mẫu sang dữ liệu thật; quá 15 giây không nhận gì thì dòng
trên cùng hiện "Mất tín hiệu".
