# gnavigator

- **Bộ nhận dạng biển báo, camera:** hễ nhãn hoặc mô hình có thay đổi, kể cả giữa lúc làm việc khác, thì phải dùng skill `bo-nhan-dang-bien-bao` để lưu phiên bản mới lên repo riêng tư `pichu124/traffic-sign-detector` trước khi kết thúc. Gói, ảnh và mô hình học từ Mapillary không đưa vào repo này.
- **Kho "Bản đồ giao thông miền Bắc"** (trộn biển báo, camera, đường): dùng skill `ban-do-giao-thong`. Mã và cách làm ở repo này; dữ liệu quét và kết quả chỉ ở repo riêng tư `pichu124/traffic-sign-detector`, không chép sang đây.
- **Cập nhật biển báo, camera cho app** (quét thêm, tìm chỗ đã tháo, dựng gói): dùng skill `cap-nhat-bien-camera`. Mỗi lần so ảnh chưa từng xem với mốc là lần cập nhật gần nhất, để thêm biển mới và bỏ biển đã tháo; bộ nhận dạng có bản mới thì đọc lại cả ảnh cũ; gói chỉ được đưa lên bằng lệnh `chot.py` của skill đó.
- **Dữ liệu Mapillary trong app:** chủ dự án đã biết điều khoản Mapillary cấm dùng cho dẫn đường và quyết định vẫn dùng trên máy mình (31/12/2026). Dữ liệu vào app bằng gói nạp riêng do `gnavtools.goi` dựng từ repo riêng tư `pichu124/maps-collector`; gói không commit vào đây và không đóng vào APK, vì cả hai đều công khai. App tự tải gói từ repo riêng tư `pichu124/traffic-sign-detector` bằng mã chỉ đọc người dùng tự dán.
- Repo công khai: không commit khoá API, khoá ký, nhật ký chuyến đi có vị trí thật.
