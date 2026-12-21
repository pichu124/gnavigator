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
`posted`, `removed`, `other_app`, `location`, `error`. Mọi bản ghi có `t` (giờ máy, ms) và `elapsed_ms` (đồng hồ đơn điệu).

**Riêng tư:** tệp ghi có vị trí GPS thật của chuyến đi. Không đưa tệp gốc vào repo (repo công khai);
chỉ đưa bản đã bỏ toạ độ hoặc làm tròn vào `tests/fixtures` khi viết bộ đọc.

## Cài trên OnePlus Ace 3 (ColorOS 16, Android 16)

1. Trên máy tính, mở trang lần dựng mới nhất của workflow `android`, tải artifact `gnav-notiflog-debug-apk`
   (cần đăng nhập GitHub), giải nén ra `notiflog-debug.apk`.
2. Chép APK sang điện thoại (cáp USB của điện thoại, Zalo "Cloud của tôi", hoặc Google Drive), mở tệp để cài.
   ColorOS hỏi cho phép cài từ nguồn này: cho phép. Nếu có màn quét bảo mật, chọn vẫn cài.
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

Chưa có tệp ghi.
