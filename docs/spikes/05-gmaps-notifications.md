# Bài thử 5: đọc thông báo dẫn đường của Google Maps

Issue: #7. Câu hỏi: đọc thông báo Google Maps có đủ tin cậy để làm nguồn dẫn đường không?
Đạt khi: phân loại đúng lượt rẽ trên 95% bản ghi; cập nhật đủ dày quanh lượt rẽ.

## App ghi: `android/notiflog`

App riêng (`io.github.pichu124.gnavigator.notiflog`, tên "gnav ghi thông báo"), không dính vào app chính.

- Ghi đầy đủ thông báo của `com.google.android.apps.maps` và của mọi app gắn loại `navigation`
  (trên máy của Bình, ROM hiện app dẫn đường với tên "G Navigation"). Với app khác chỉ ghi tên gói và kênh
  (bản ghi `other_app`, mỗi cặp gói–kênh một lần), không ghi nội dung.
- Ghi nguyên dạng mỗi lần thông báo hiện hoặc đổi: mọi khoá trong `extras`, cờ (`flags`, gồm cờ Live Updates
  của Android 16), kênh, ảnh mũi tên rẽ lưu PNG theo mã băm trong `icons/`.
- Trong lúc ghi chuyến, chạy dịch vụ tiền cảnh và nhận vị trí qua `PASSIVE_PROVIDER`: chỉ là vị trí
  Google Maps đã lấy, không bật GPS thêm.
- Mỗi chuyến một tệp `trip-YYYYMMDD-HHMMSS.jsonl`; bản ghi đầu ghi máy, bản Android, ROM, ngôn ngữ, phiên bản Google Maps.
- Nút "Xuất tệp ghi" nén mọi tệp thành `gnav-notiflog-*.zip` trong Tải xuống và mở bảng chia sẻ.

Các loại bản ghi (`type`): `session_start`, `session_end`, `listener_connected`, `listener_disconnected`,
`posted`, `removed`, `other_app`, `location`, `tick`, `screen`, `error`. Mọi bản ghi có `t` (giờ máy, ms) và `elapsed_ms` (đồng hồ đơn điệu).

**Riêng tư:** tệp ghi có vị trí GPS thật của chuyến đi. Không đưa tệp gốc vào repo (repo công khai);
chỉ đưa bản đã bỏ toạ độ hoặc làm tròn vào `tests/fixtures` khi viết bộ đọc.

## Cài trên OnePlus Ace 3 (ColorOS 16, Android 16)

1. Trên điện thoại, mở link https://github.com/pichu124/gnavigator/releases/download/dev/gnav-notiflog.apk
   bằng trình duyệt. Tệp tải về luôn là bản mới nhất.
2. Mở tệp vừa tải để cài. ColorOS hỏi cho phép trình duyệt cài ứng dụng: cho phép. Nếu có màn quét bảo mật,
   chọn vẫn cài.
3. Mở app, bấm **1. Cấp quyền đọc thông báo**, bật cho "gnav ghi thông báo".
   - Nếu công tắc bị khoá và báo **"Cài đặt bị hạn chế"**: vào Cài đặt → Ứng dụng → gnav ghi thông báo →
     nút ⋮ góc trên → **Cho phép cài đặt bị hạn chế**, rồi bật lại. Android chặn quyền này với app cài từ tệp.
4. Bấm **2. Cấp quyền vị trí và thông báo**: chọn "Khi dùng ứng dụng" và "Chính xác".
5. Bấm **3. Cho phép chạy nền**: chọn Cho phép. Thêm trên ColorOS:
   - Cài đặt → Pin → (Quản lý pin ứng dụng) → gnav ghi thông báo → **Cho phép hoạt động nền**, bật **Tự khởi chạy**.
   - Mở màn đa nhiệm, kéo thẻ app xuống để **khoá** (biểu tượng ổ khoá), tránh bị dọn.

Bản dựng sau cài đè lên bản trước được (CI giữ cùng khoá ký). Nếu cài đè báo lỗi chữ ký thì xuất tệp ghi
trước rồi mới gỡ app, vì gỡ app là mất tệp ghi.

## Cách ghi một chuyến

1. Mở app, bấm **Bắt đầu chuyến**. Thanh thông báo hiện "Đang ghi thông báo Google Maps".
2. Mở Google Maps (giao diện tiếng Việt), chọn đúng phương tiện (ô tô hoặc xe máy), bắt đầu dẫn đường.
3. Đi bình thường; không cần mở lại app. Màn hình điện thoại tắt cũng được.
4. Đến nơi, mở app, bấm **Kết thúc chuyến**, rồi **Xuất tệp ghi** và gửi tệp zip.

Cần ít nhất 2 chuyến: một ô tô, một xe máy, mỗi chuyến nên có từ 10 lượt rẽ, có vòng xuyến và đoạn
quay đầu nếu được. Nếu muốn thử trước ở nhà: bắt đầu dẫn đường khi đang đứng yên cũng ghi được thông báo
đầu tiên, đủ để kiểm tra app chạy.

## Ghi nhận trên máy của Bình

- OnePlus Ace 3, ColorOS 16.0.5 (Android 16), bản ROM Trung Quốc.
- App dẫn đường hiện tên "G Navigation"; kênh thông báo: "App announcements", "Navigation status" (im lặng),
  "G Navigation news". "Show Live Updates on Live Alerts" đang tắt (mặc định).
- Bản 0.1.0: thanh tiêu đề che nút 1 trên Android 16 (app vẽ tràn màn hình); sửa ở 0.1.1.

## Kết quả

### Lần ghi 1 (21/12/2026, thử ngắn ở nhà, bản 0.1.2)

Xe máy, tuyến khoảng 700 m đi thẳng một đường, khoảng 2,5 phút dẫn đường. Google Maps 26.50.01, ngôn ngữ máy
`en-US`. Tệp gốc không đưa vào repo (có vị trí thật).

**Đọc được.** Gói là `com.google.android.apps.maps` ("G Navigation" chỉ là tên hiển thị trên ROM Trung Quốc).
66 bản ghi `posted`, cùng `id = 1`, `category = navigation`, `ongoing`. Kênh đổi qua lại giữa `1_foreground_1`
và `1_2` trong cùng một lần dẫn đường, nên không lọc theo kênh. Không có `RemoteViews` riêng, không có nút bấm.

| Trường | Nội dung | Ví dụ (đã thay tên) |
|---|---|---|
| `android.title` | khoảng cách đến bước kế tiếp | `700 m`, rỗng khi sắp tới |
| `android.text` | đường hoặc điểm đến của bước kế tiếp | `<đường A> toward <ngõ B>`, `<điểm đến> / <đường>, <phường>` |
| `android.subText` | thời gian còn lại · quãng còn lại · giờ đến | `3 min · 700 m · 4:52 PM ETA` |
| `android.largeIcon` | ảnh mũi tên 144×144, trắng trên nền trong | đi thẳng; điểm đến trên đường |

- Khoảng cách và quãng đường dùng dấu cách không ngắt (U+00A0) trước "m"; phân tách bằng " · ".
- Chữ cố định theo ngôn ngữ máy (tiếng Anh ở lần này); tên đường giữ tiếng Việt có dấu.
- Khoảng cách bước kế tiếp: bước 50 m khi còn xa, bước 10 m dưới 300 m. Cập nhật 1–2 giây một lần khi đang chạy.
- `android.shortCriticalText` rỗng, `progress = 0`: Live Updates đang tắt, thông báo kiểu cũ.
- Lúc đầu có thông báo riêng "Starting navigation…" và "Usual traffic on your route" (kênh `1_2`, id khác);
  cuối chuyến có thông báo hỏi đánh giá, và một thông báo kênh `OtherChannel` chứa email tài khoản.
  **Bộ đọc phải bỏ qua các thông báo này; fixture phải xoá email.**
- Chỉ có 2 kiểu mũi tên vì tuyến không có lượt rẽ. Cần chuyến có rẽ trái, rẽ phải, quay đầu, vòng xuyến.
- `PASSIVE_PROVIDER` nhận được vị trí GPS của Maps: 157 điểm GPS, 6 điểm mạng.

**Vấn đề lớn: ColorOS đóng băng app khi đang ghi.** Theo giờ gốc (`post_time`, `fix_time`), thông báo và vị trí
trải đều suốt chuyến, nhưng app chỉ nhận được tất cả trong khoảng 1 giây lúc Bình mở lại app (`t` ≈ 450 s).
Dịch vụ tiền cảnh loại vị trí và quyền bỏ tối ưu pin không đủ để giữ app chạy. Lần này không mất bản ghi
(nhận dồn đủ), nhưng app dẫn đường thật cần nhận ngay. Bản 0.1.3 thêm wake lock một phần và bản ghi `tick` mỗi 5 giây
(kèm `screen_on`) để đo lại; lần ghi sau cần bật thêm các cài đặt chạy nền của ColorOS ở mục cài đặt bên trên.
Điều kiện lần này: màn hình tắt suốt chuyến; **chưa** bật "Cho phép hoạt động nền", "Tự khởi chạy" và chưa khoá app
trong đa nhiệm (chỉ có quyền bỏ tối ưu pin). Lần ghi sau bật đủ để biết các cài đặt này có đủ không.

### Lần ghi 2 (22/12/2026, đi làm buổi sáng, khoảng 16 phút)

**Màn hình tắt suốt chuyến.** Bản app nhiều khả năng vẫn là 0.1.2 (Bình đã tải 0.1.3 nhưng tệp không có bản ghi `tick`; từ 0.1.4 tệp ghi số phiên bản). Đã bật **Allow background activity** (ColorOS 16 gộp các công tắc chạy nền
thành 3 lựa chọn; mặc định là Smart mode) và khoá app trong đa nhiệm.

- **Không còn bị đóng băng.** Thông báo đến app chậm hơn `post_time` tối đa 1,1 s (trung vị 0,1 s); vị trí chậm tối đa 4,2 s.
  900 điểm vị trí trong 16 phút. Như vậy nguyên nhân lần 1 là chế độ Smart mode, không phải giới hạn của Android.
- 295 thông báo của Maps; 288 bản cập nhật dẫn đường, bộ đọc đọc được cả 288 (kiểm bằng bản chép Python của cùng quy tắc).
  Bỏ qua đúng: 3 "Starting navigation…" (Bình bắt đầu dẫn đường 3 lần), 1 báo kẹt xe, 1 hỏi đánh giá, 1 thông báo tài khoản.
- 1 lần **"Rerouting..."**: dòng chữ là "Rerouting...", tiêu đề và dòng phụ rỗng.
- Dòng đường có thể bắt đầu bằng "toward" mà không có tên đường trước. Tên đường dùng viết tắt: "P." (phố), "Đ." (đường),
  "Ng." (ngõ). Có dạng "<đường> / <tên khác>" khi đường có hai tên (ví dụ tên đường và tên vành đai).
- Khoảng cách dùng "km" với dấu chấm thập phân ("2.9 km") khi còn xa.
- Đoạn đường thẳng dài, thông báo có thể không đổi tới 69 s (khoảng cách tính theo 0,1 km); trung vị 1 s.
  Đồng hồ nên tự trừ khoảng cách theo GPS giữa hai lần cập nhật.

**Ảnh mũi tên:** cùng kiểu thì cùng ảnh (cùng mã băm) ở cả hai chuyến. Bảng tạm trong `Maneuver.kt`:

| Ảnh | Kiểu | Số bản cập nhật ở lần 2 |
|---|---|---:|
| mũi tên thẳng, đuôi gạch | bắt đầu đi theo đường | 9 |
| rẽ phải | `RIGHT` | 62 |
| rẽ trái | `LEFT` | 19 |
| quay đầu (vòng bên trái) | `U_TURN` | 35 |
| vòng xuyến, ra bên phải | `ROUNDABOUT` | 15 |
| nhập vào đường chính từ bên trái | `MERGE` | 8 |
| hai nhánh nhập làm một | `CONTINUE` | 83 |
| ghim điểm đến bên đường | `DESTINATION` | 57 |

Bảng được lập từ chính chuyến này nên chưa đo được độ đúng trên chuyến mới; cần thêm chuyến (nhất là ô tô, rẽ nhánh,
lối ra cao tốc) để kiểm. App thật nên phân loại theo hình dạng ảnh, vì đổi phiên bản Maps có thể đổi ảnh.

**Bộ đọc:** `android/app/.../gmaps/NavNotification.kt` (có kiểm thử), viết theo lần ghi 1: lọc thông báo dẫn đường đang chạy,
tách khoảng cách bước kế tiếp, đường/hướng, thời gian và quãng còn lại, giờ đến. Dạng chữ tiếng Việt mới là đoán.
Nhận kiểu mũi tên bằng bảng mã ảnh (`Maneuver.kt`), ảnh lạ thì nhận theo hình dạng (`ArrowShape.kt`) và giữ hình lại (`ArrowLog.kt`); nhận trạng thái tìm lại đường (`isRerouting`).

**Tóm tắt tệp ghi:** `python -m gnavtools.triplog <tệp.zip>` (trong `tools/`) in độ trễ, đóng băng, số cập nhật đọc được,
kiểu mũi tên và mã ảnh lạ; không in nội dung hay toạ độ.

**Ngôn ngữ:** Bình dùng tiếng Anh hay tiếng Việt đều được. Giữ tiếng Anh (ngôn ngữ máy hiện tại); bộ đọc vẫn nên
nhận cả hai dạng chữ, vì Maps có thể đổi theo ngôn ngữ máy.

### Rút ra từ chuyến ngày 25/12/2026 (app 0.5.4)

Bản đồ trên điện thoại gần như đứng yên, cảnh báo và góc rẽ không chạy ở phần lớn chuyến. Từ 0.5.5:

- **Xin thẳng `GPS_PROVIDER`.** `requestLocationUpdates("fused", 1000, …)` kiểu cũ được Android đổi thành mức cân bằng pin
  (`QUALITY_BALANCED_POWER_ACCURACY`), máy được phép không bật GPS. Nguồn "fused" chỉ còn để lấp chỗ GPS im hoặc kém.
- **Tự bật dịch vụ vị trí từ phía sau cần hai thứ:** quyền vị trí "Luôn cho phép" và miễn tiết kiệm pin. Dịch vụ đọc
  thông báo không nằm trong [danh sách được miễn](https://developer.android.com/develop/background-work/services/fgs/restrictions-bg-start).
  Thiếu một trong hai thì app chỉ bật được khi đang hiện trên màn hình, nên có thông báo nhắc để chạm vào.
- **Thông báo dẫn đường mất chưa chắc là hết chuyến.** Đổi tuyến thì Maps gỡ thông báo (id 1) rồi đăng lại sau 7 tới 65 giây
  (lần ghi 2). App đợi 2 phút. Thông báo "Usual traffic on your route" (id 1532) mất thì bỏ qua.
- Trang "Chi tiết kỹ thuật" có dòng "Chuyến gần nhất" (số lần nhận vị trí, quãng im dài nhất, độ trễ) và "Không tự bật được".
