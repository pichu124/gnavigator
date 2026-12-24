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

Gửi trong lúc lái, kể cả khi không đặt điểm đến: ngay khi đổi giới hạn, tên đường hay trạng thái vượt; còn lại
tối đa 2 giây một lần. Phía điện thoại: `SafetyEngine` (gói `safety`). Màn mẫu dùng các khoá này trong thông điệp `g` cho gọn.

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `lim` | số | giới hạn tốc độ (km/h); `0` = không rõ |
| `c` | số | độ tin cậy: `0` không rõ, `1` mặc định theo loại đường, hoặc chưa chắc đang ở đường nào (khi đó `lim` là mức thấp, `o` tính theo mức cao), `2` OSM hoặc Bình xác nhận |
| `o` | đúng/sai | đang vượt |
| `cam` | số | mét tới camera phía trước; `-1` = không có |
| `cu` | số | như `cam`, cho camera chưa chắc chắn (dự kiến lắp, hoặc vị trí ước); chỉ khác `-1` khi `cam` là `-1`. Vẽ kiểu khác, không bao giờ kèm `K`. Bản đồng hồ 0.3.0 trở về trước bỏ qua khoá này |
| `kmh` | số | tốc độ hiện tại theo GPS điện thoại |
| `rn` | chữ | tên đường đang đi; rỗng nếu không rõ |

## `a` cảnh báo (điện thoại → đồng hồ)

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `p` | chữ 1 ký tự | kiểu rung: `L` `R` `U` `O` `D` `?` như trường `m` của `g`; `K` camera phía trước; `V` đang vượt tốc độ |

Rẽ báo hai lần: còn 300 m và còn 50 m; điểm đến chỉ báo lúc tới (`TurnAlerts`). `V` khi vượt từ 5 km/h trong 2 giây,
nhắc lại sau 15 giây. `K` khi còn 300 m, chỉ với camera đo tốc độ hoặc khi đang vượt.

## `p` camera quanh đây (điện thoại → đồng hồ)

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `q` | mảng số | tối đa 12 điểm trong 2 km: vĩ độ, kinh độ xen kẽ, đơn vị 1/100000 độ. Gửi lại sau mỗi 500 m. Chỉ có camera chắc chắn |

## `r` hình tuyến (điện thoại → đồng hồ)

**Khi Google Maps dẫn**: thông báo của Google không có hình tuyến, nên điện thoại tự tìm góc rẽ trái/phải sắp tới trên bản đồ của mình
(`route/CornerFinder.kt`: đúng phía, đúng khoảng cách, đúng tên phố, không ngược chiều hay cấm rẽ) và gửi một khúc ngắn từ chỗ đang đi, qua góc,
tới 300 m sau góc. Chỉ gửi từ 300 m trước chỗ rẽ và khi hai lần tìm liền nhau ra cùng một góc; không chắc thì không gửi. Đi qua góc 100 m, đi lệch
hoặc Google tìm lại đường thì gửi `q` rỗng để đồng hồ xoá (`route/GoogleLine.kt`). Số hiệu bắt đầu từ 100001 để không trùng tuyến tự tính.

**Khi điện thoại tự tính tuyến**: mỗi lần gửi một khúc từ chỗ đang đi tới
20 km phía trước, rút gọn còn tối đa 240 điểm (`RouteGuide.shapeMessages`) và chia khối 60 điểm; còn dưới 5 km thì điện thoại gửi khúc kế tiếp với số hiệu mới. Đồng hồ vẽ khi đủ mọi khối cùng số hiệu (`Session.onRouteChunk`).

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | số | số hiệu tuyến; tăng mỗi lần tính lại |
| `i` | số | khối thứ mấy, từ 0 |
| `of` | số | tổng số khối |
| `q` | mảng số | vĩ độ, kinh độ xen kẽ, đơn vị 1/100000 độ |

## `c` lệnh (điện thoại → đồng hồ)

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `x` | chữ | `end`: hết dẫn đường (Google Maps tắt, hoặc tuyến tự tính đã tới nơi hay bị dừng); đồng hồ xoá đường tuyến, hiện "Hết dẫn đường", hoặc màn tốc độ nếu vẫn đang nhận `s`. `stop`: điện thoại dừng cảnh báo tốc độ |

## Cách gửi

Phía điện thoại (`link/Relay.kt`): bỏ thông điệp giống hệt cái vừa gửi trong 8 giây (quá 8 giây gửi lại để
đồng hồ biết điện thoại còn sống); mỗi lúc chỉ một thông điệp đang gửi, trong lúc chờ chỉ giữ cái mới nhất
của mỗi loại, gửi theo thứ tự `a`, `c`, `g`, `s`, `p`, `r` (mỗi khối `r` giữ riêng; sau hai lần `g`/`s` thì nhường một lượt cho `p` hoặc `r`); cảnh báo chờ quá 4 giây thì bỏ.
Khi Google Maps im lặng (đứng yên), điện thoại nhắc lại thông điệp `g` (hoặc `s`) cuối sau mỗi 8 giây.
`p` và `r` chỉ phát một lần, nên lần gửi hỏng được gửi lại, tối đa 5 lần.
Phía đồng hồ: thông điệp đầu tiên chuyển màn từ dữ liệu mẫu sang dữ liệu thật; quá 15 giây không nhận gì thì dòng
trên cùng hiện "Mất tín hiệu".
