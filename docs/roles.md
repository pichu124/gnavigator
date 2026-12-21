# Phân vai và chia việc

Spec đi kèm: [`docs/plan.md`](plan.md). Việc được theo dõi bằng GitHub issues; mỗi issue có một nhãn `role:*` chỉ người làm chính.

## Các vai

| Vai | Nhãn | Ai | Làm gì |
|---|---|---|---|
| Chủ dự án | `role:binh` | Bình | Chốt ở cổng quyết định; giữ khoá API, tài khoản và thiết bị; chạy thử ngoài đường; chấm tuyến; xác nhận giới hạn tốc độ |
| Kiến trúc sư và lập trình chính | `role:claude-cloud` | Phiên Claude Code trên cloud, repo `pichu124/gnavigator` | Code không cần thiết bị: giao thức, logic Kotlin thuần, công cụ Python, kiểm thử đơn vị, báo cáo bài thử, `docs/decisions.md`, kế hoạch từng giai đoạn, issues |
| Máy dựng | `role:ci` | GitHub Actions | Dựng APK, chạy kiểm thử, tải bản trích OSM. App đồng hồ dựng trên máy của Bình (xem `docs/ci.md`) |
| Tay nối thiết bị | `role:device` | Phiên Claude Code trên máy của Bình (hoặc máy gắn vào qua Remote Control); nếu không có thì Bình làm theo script | `adb install`, chép `.prg` vào đồng hồ, chạy trình giả lập, lấy log |
| Trợ lý khối lượng lớn | `role:gemini` | Gemini, qua plugin `gemini-delegate` | Chép ảnh danh sách camera thành CSV; đọc điều khoản dài và Thông tư 38 để đối chiếu chéo |

Một issue có thể mang nhiều nhãn `role:*`; phần việc của từng vai được ghi trong thân issue.

## Giới hạn của phiên cloud (tại ngày 2026-12-20)

- Không cắm được cáp tới đồng hồ hay điện thoại; chưa có máy tính nào của Bình được gắn vào phiên.
- Mạng chặn các host sau: `developer.garmin.com` (Connect IQ SDK), `dl.google.com` (Android SDK), `download.geofabrik.de` (bản trích OSM), API của HERE và Vietmap. Vì vậy việc dựng, tải dữ liệu và gọi API chạy trên GitHub Actions hoặc máy của Bình, trừ khi các host này được mở cho môi trường cloud.

## Giai đoạn 0: ai làm gì

| # | Phiên cloud | Bình / thiết bị | Gemini |
|---|---|---|---|
| 1 Liên kết | App thử hai phía, script đo độ trễ, phân tích log, báo cáo | Cài app, chạy 10 phút, gửi log | — |
| 2 MapView | App thử: tuyến 200 điểm, 20 điểm đánh dấu, `MapTrackView` | Chạy trên trình giả lập và đồng hồ, chụp ảnh | — |
| 3 Màn hình và rung | App thử các chính sách đánh thức và chuỗi rung | Chạy thử xe máy, chấm có phân biệt được trái/phải không | — |
| 4 Chữ Việt | Màn mẫu; phông bitmap nếu cần | Xem trên đồng hồ thật | — |
| 5 Thông báo Google Maps | App ghi thông báo; parser theo bản ghi thật; đo tỉ lệ đúng | Đi 2 chuyến (xe máy, ô tô) có bật ghi | — |
| 6 Nguồn dẫn đường | Script lấy tuyến HERE/Vietmap (chạy trên CI hoặc máy Bình); bảng so sánh | Đưa 10 cặp điểm đi–đến, khoá API, tuyến OsmAnd; chấm 10 tuyến | Đọc điều khoản HERE, Vietmap, OsmAnd |
| 7 Dữ liệu | Đo độ phủ maxspeed trong OSM; định vị nút giao; nhập thử một đợt camera | Kiểm chứng khoảng 20 đoạn ngoài thực tế | Chép ảnh danh sách camera thành CSV |
| Cổng quyết định | Trang tổng hợp kèm khuyến nghị | Chốt 3 việc | — |

### Tiến độ (21/12/2026)

| # | Đã xong phía cloud | Đang chờ Bình |
|---|---|---|
| 1 Liên kết | App đồng hồ `watch-spikes` (trang 1) và APK `gnav-linktest`; chưa dựng thử app đồng hồ | Dựng `watch-spikes`, chép vào đồng hồ (cần cáp), chạy 10 phút, gửi zip |
| 2 MapView | Trang 2 của `watch-spikes` | Chạy trên trình giả lập, rồi trên đồng hồ |
| 3 Màn hình, rung | Trang 3 của `watch-spikes` | Chạy trên đồng hồ, chấm phân biệt rung trái/phải |
| 4 Chữ Việt | Xong trên trình giả lập | Xem trên đồng hồ thật |
| 5 Thông báo | APK `gnav-notiflog`, hướng dẫn cài trên ColorOS | Cài, đi 1 chuyến xe máy + 1 chuyến ô tô, gửi zip |
| 6 Nguồn dẫn đường | Đọc tài liệu, điều khoản (`docs/spikes/06-routing-sources.md`) | 10 cặp điểm đi–đến; cài OsmAnd; khoá Vietmap nếu thử |
| 7 Dữ liệu | Độ phủ OSM; 195 + 276 điểm camera; chọn 20 tuyến kiểm tra | Rà tay camera; kiểm tra biển ở 20 tuyến |

### Thứ tự

1. Làm được ngay trên cloud: bài 7 (phần dữ liệu) và đọc điều khoản cho bài 6.
2. Cần CI dựng được APK và `.prg` trước: bài 1 → 4 → 3 → 2. Bài 4 và bài 2 chạy được trên trình giả lập.
3. Bài 5 bắt đầu sớm vì phải chờ Bình đi đường.

## Giai đoạn 1–4

- Phiên cloud: kế hoạch triển khai từng giai đoạn trong `docs/superpowers/plans/`, toàn bộ code kèm kiểm thử phát lại, sổ tay vận hành.
- GitHub Actions: dựng và kiểm thử mỗi commit.
- Bình: cài bản dựng, chạy thử nghiệm thu cuối mỗi giai đoạn (mẫu trong `docs/field-tests/`), xác nhận giá trị tốc độ, tự nhập một đợt camera mới (nghiệm thu Giai đoạn 4).
- Gemini: chép ảnh danh sách camera thành CSV mỗi đợt mới.

## Việc của Bình trước khi bắt đầu (một lần)

1. Cài Connect IQ SDK Manager, SDK mới nhất và tệp thiết bị `fr965`; tạo khoá nhà phát triển và đưa vào GitHub Secrets của repo.
2. Cài Android Studio hoặc bộ dòng lệnh Android, bật gỡ lỗi USB; báo mẫu điện thoại và phiên bản Android.
3. Liệt kê 10 cặp điểm đi–đến: 5 cho xe máy, 5 cho ô tô.
4. Đăng ký HERE và bản dùng thử Vietmap; khoá để trong biến môi trường trên máy hoặc GitHub Secrets, không dán vào chat hay repo.
5. Cài OsmAnd và bản đồ Việt Nam; kiểm tra đồng hồ đã có bản đồ Việt Nam.
6. Nếu muốn phiên cloud điều khiển thiết bị: bật Remote Control trên máy có cáp.
