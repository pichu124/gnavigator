# CI

Ba workflow chạy mỗi lần push hoặc mở PR có thay đổi trong thư mục tương ứng; chạy tay được ở tab Actions (Run workflow).

| Workflow | Thư mục | Kết quả (artifact) |
|---|---|---|
| `android` | `android/` | 3 APK debug; riêng nhánh `main` thì đăng lên bản phát hành [`dev`](https://github.com/pichu124/gnavigator/releases/tag/dev) |
| `watch` | `watch/` | Tạm không dùng; dựng trên máy (xem dưới) |
| `data` | `tools/` | `hanoi-osm-coverage`: `hanoi.osm.pbf`, báo cáo độ phủ |

Khi một bước dựng lỗi, 40 dòng cuối của log được đưa thành annotation, nên đọc được lỗi qua API check-runs mà không cần tải log.

## App đồng hồ: dựng trên máy của Bình

CI không dựng được app đồng hồ. Tài khoản Garmin đòi mã bảo mật gửi qua email mỗi khi đăng nhập từ máy lạ, nên máy CI không đăng nhập được để tải SDK và tệp thiết bị. Workflow `watch` vẫn còn đó nhưng tự bỏ qua bước dựng khi không có secret. Công cụ tải SDK trong đó được ghim theo phiên bản và SHA-256; mật khẩu Garmin và khoá nhà phát triển chỉ đưa vào đúng bước cần.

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

**APK:** mỗi lần push lên `main` có thay đổi trong `android/` (hoặc chạy tay trên `main`), workflow `android` dựng xong thì thay các tệp trong bản phát hành
`dev`. Nhánh khác và pull request chỉ được dựng và test. Đã có lần dựng mới hơn trên `main` thì lần cũ không phát hành nữa, nên bản cũ không đè bản mới. Link cố định, mở thẳng trên điện thoại được, không cần đăng nhập hay giải nén:

| App | Link tải |
|---|---|
| gnav ghi thông báo (bài thử 5) | https://github.com/pichu124/gnavigator/releases/download/dev/gnav-notiflog.apk |
| gnav thử liên kết (bài thử 1) | https://github.com/pichu124/gnavigator/releases/download/dev/gnav-linktest.apk |
| gnavigator (app chính) | https://github.com/pichu124/gnavigator/releases/download/dev/gnavigator.apk |

Trong lúc workflow đang thay tệp (vài giây), link có thể báo 404; đợi một chút rồi mở lại. Tiêu đề bản phát hành
ghi commit đã dựng. Repo công khai nên ai có link cũng tải được; APK debug không chứa khoá hay dữ liệu cá nhân.

Artifact của từng lần chạy vẫn còn trong tab Actions (cần đăng nhập GitHub). Cài bằng cáp: `adb install -r <tệp>.apk`.

## App điện thoại tự cập nhật

- Mỗi lần phát hành từ `main`, workflow `android` đăng `gnavigator.apk` kèm `update.properties` (tạo bởi `.github/scripts/update-info.sh`) lên bản phát hành `dev`. App đọc tệp này khi mở (tối đa 6 giờ một lần) và mỗi ngày một lần khi có Wi-Fi; lần chạy ngầm chỉ tự cài khi màn hình đang tắt, không thì nhắc bằng thông báo. Lần chạy ngầm này cũng lấy gói biển báo mới, kể cả khi đã tắt tự cập nhật app.
- App chỉ mời cập nhật khi **`versionCode` tăng**. Muốn đưa bản mới tới máy: tăng `versionCode`, `versionName` trong `android/app/build.gradle.kts` và viết lại `android/app/whatsnew.txt`.
- App đối chiếu SHA-256 của tệp tải về; Android chỉ cho cài đè khi cùng khoá ký. Không cài khi đang dẫn đường hoặc đang cảnh báo.
- Khoá ký nằm trong secret `ANDROID_KEYSTORE_B64` của repo, chủ dự án giữ thêm một bản (`gnavigator-android.keystore`) ngoài repo. Lỡ mất secret thì tạo lại từ bản đó: trong PowerShell chạy `[Convert]::ToBase64String([IO.File]::ReadAllBytes('<đường dẫn>\gnavigator-android.keystore')) | Set-Clipboard` rồi dán vào ô Secret. Workflow `android` so dấu chứng chỉ (`SIGNING_CERT_SHA256`) và **không phát hành** nếu khoá đã đổi. Mất cả hai bản thì phải tạo khoá mới, sửa dấu này, và gỡ app cài lại một lần.
