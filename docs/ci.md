# CI

Ba workflow chạy mỗi lần push hoặc mở PR có thay đổi trong thư mục tương ứng; chạy tay được ở tab Actions (Run workflow).

| Workflow | Thư mục | Kết quả (artifact) |
|---|---|---|
| `android` | `android/` | `gnavigator-debug-apk` |
| `watch` | `watch/` | Tạm không dùng; dựng trên máy (xem dưới) |
| `data` | `tools/` | `hanoi-osm-coverage`: `hanoi.osm.pbf`, báo cáo độ phủ |

Khi một bước dựng lỗi, 40 dòng cuối của log được đưa thành annotation, nên đọc được lỗi qua API check-runs mà không cần tải log.

## App đồng hồ: dựng trên máy của Bình

CI không dựng được app đồng hồ. Tài khoản Garmin đòi mã bảo mật gửi qua email mỗi khi đăng nhập từ máy lạ, nên máy CI không đăng nhập được để tải SDK và tệp thiết bị. Workflow `watch` vẫn còn đó nhưng tự bỏ qua bước dựng khi không có secret.

Cách dựng trên máy (Windows):

1. Cài Java 21: `winget install EclipseAdoptium.Temurin.21.JDK`.
2. Cài Connect IQ SDK Manager, tải SDK mới nhất (**Use as Current SDK**) và thiết bị Forerunner 965.
3. Cài VS Code và extension **Monkey C**. Chạy **Monkey C: Verify Installation**, rồi **Monkey C: Generate a Developer Key**. Lưu khoá ngoài thư mục repo.
4. `git clone https://github.com/pichu124/gnavigator`, rồi `code watch`.
5. **Chạy trên trình giả lập:** Ctrl+F5.
   - Lần đầu, nếu trình giả lập trống hoặc chỉ hiện tam giác xanh, giữ trình giả lập mở và bấm Ctrl+F5 lần nữa.
6. **Dựng cho đồng hồ:** Ctrl+Shift+P → **Monkey C: Build for Device**. Chép tệp `.prg` vào `GARMIN/APPS/` trên đồng hồ.

App thử của Giai đoạn 0 nằm trong `watch-spikes/`; dựng y như trên nhưng mở bằng `code watch-spikes`.

Về sau, máy của Bình có thể làm máy dựng cho GitHub (self-hosted runner), vì máy đó đã có SDK.

## Cài bản dựng

1. Mở lần chạy workflow trong tab Actions và tải artifact (cần đăng nhập GitHub).
2. **APK:** `adb install -r app-debug.apk`.
