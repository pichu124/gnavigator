# CI

Ba workflow chạy mỗi lần push hoặc mở PR có thay đổi trong thư mục tương ứng; chạy tay được ở tab Actions (Run workflow).

| Workflow | Thư mục | Kết quả (artifact) |
|---|---|---|
| `android` | `android/` | `gnavigator-debug-apk` |
| `watch` | `watch/` | `gnavigator-fr965-prg` |
| `data` | `tools/` | `hanoi-osm-coverage`: `hanoi.osm.pbf`, báo cáo độ phủ |

Khi một bước dựng lỗi, 40 dòng cuối của log được đưa thành annotation, nên đọc được lỗi qua API check-runs mà không cần tải log.

## Cấu hình cho `watch`

Repo đang public, nên mọi thứ dưới đây phải để trong **Settings → Secrets and variables → Actions**, không bao giờ commit vào repo.

| Tên | Loại | Nội dung |
|---|---|---|
| `GARMIN_USERNAME` | Secret | Email tài khoản Garmin, dùng để tải SDK và tệp thiết bị `fr965` |
| `GARMIN_PASSWORD` | Secret | Mật khẩu tài khoản đó |
| `CIQ_AGREEMENT_HASH` | Variable | Hash của thoả thuận Connect IQ SDK; lấy sau khi Bình đã đọc thoả thuận (xem dưới) |
| `CIQ_DEVELOPER_KEY_B64` | Secret, tuỳ chọn | Khoá nhà phát triển dạng DER, mã hoá base64. Thiếu thì CI tạo khoá tạm cho từng bản dựng |
| `CIQ_SDK_VERSION` | Variable, tuỳ chọn | Ràng buộc phiên bản SDK, mặc định `>=7.0.0` (bản mới nhất) |

Khi thiếu ba giá trị đầu, job `watch` bỏ qua bước dựng và báo cảnh báo, không báo lỗi.

### Lấy hash thoả thuận

Trên máy của Bình:

```bash
curl -s https://raw.githubusercontent.com/lindell/connect-iq-sdk-manager-cli/master/install.sh | sh
connect-iq-sdk-manager agreement view   # đọc thoả thuận; dòng cuối in "Current Hash: ..."
```

Chép giá trị hash vào variable `CIQ_AGREEMENT_HASH`. Khi Garmin đổi thoả thuận, CI sẽ báo hash cũ và phải làm lại bước này.

### Khoá nhà phát triển

Nếu đã có khoá tạo từ VS Code (`developer_key.der`):

```bash
base64 -w0 developer_key.der    # macOS: base64 -i developer_key.der
```

Dán chuỗi kết quả vào secret `CIQ_DEVELOPER_KEY_B64`. Nên dùng một khoá cố định để mọi bản dựng được ký giống nhau. Ảnh hưởng của việc đổi khoá lên dữ liệu đã lưu trong app trên đồng hồ chưa được kiểm tra.

### Rủi ro đã biết

- Đăng nhập dùng công cụ cộng đồng [lindell/connect-iq-sdk-manager-cli](https://github.com/lindell/connect-iq-sdk-manager-cli), không phải công cụ của Garmin.
- Nếu tài khoản Garmin bật xác thực hai bước hoặc Garmin đổi trang đăng nhập, bước đăng nhập có thể hỏng. Khi đó dựng `.prg` trên máy Bình bằng VS Code.

## Cài bản dựng

1. Mở lần chạy workflow trong tab Actions và tải artifact (cần đăng nhập GitHub).
2. **APK:** `adb install -r app-debug.apk`.
3. **`.prg`:** cắm đồng hồ, chép tệp vào thư mục `GARMIN/APPS/` trên đồng hồ, rồi rút cáp.
