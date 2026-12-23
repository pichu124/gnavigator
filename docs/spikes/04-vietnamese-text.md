# Bài thử 4: chữ Việt và hình vẽ trên màn dẫn đường

Trạng thái: **đang làm**. Issue: #6.

## Lần chạy 1 (2026-12-21, trình giả lập)

Môi trường: Connect IQ SDK 9.3.1, trình giả lập Forerunner 965 (bản 5.2.0), Windows, Java Temurin 21. App: `watch/` ở commit 8723cf4.

Kết quả:

- **Phông hệ thống hiện đủ dấu tiếng Việt.** "ễ" và "ị" trong "Nguyễn Thị Minh Khai" hiển thị đúng ở `FONT_MEDIUM`; chưa cần nhúng phông bitmap.
- **Tên đường dài bị cắt ở mép màn tròn** khi vẽ một dòng ở `FONT_MEDIUM`: mất chữ "N" đầu và chữ "i" cuối.
- `FONT_NUMBER_MEDIUM` cho "250 m" rõ, vừa màn.
- Bộ nhớ app: 5,4 / 763,6 kB.
- Có cảnh báo: biểu tượng app 70×70 không đúng cỡ mà fr965 yêu cầu.

## Lần chạy 2 và 3 (2026-12-21, trình giả lập)

- **Lần 2:** dùng `Graphics.fitTextToArea` với khung rộng 76% màn hình, cao 2 × `getFontHeight`. Hàm không xuống dòng mà cắt thành "Nguyễn Thị…", tức là chỉ cho một dòng. Không dùng hàm này cho tên đường.
- **Lần 3 (commit dbcbb0f):** tự ngắt theo từ bằng `getTextWidthInPixels`, tối đa 2 dòng, rộng tối đa 76% màn hình, có dấu "…" khi vẫn không vừa. Kết quả: "Nguyễn Thị" / "Minh Khai", đủ dấu, nằm gọn trong màn tròn. Bộ nhớ 5,9 / 763,6 kB.

## Màn dẫn đường mẫu (22/12/2026, chưa dựng thử)

App `watch/` giờ là màn dẫn đường đầy đủ theo `docs/plan.md`, chạy bằng dữ liệu mẫu:

- Trên cùng: giờ đến · quãng còn lại. Giữa: mũi tên (vẽ bằng đường và đa giác, bật khử răng cưa), khoảng cách số lớn
  + đơn vị nhỏ, tên đường tối đa 2 dòng. Vành ngoài: tiến độ tới lượt rẽ (xanh). Góc dưới trái: biển tốc độ
  (viền đỏ; viền xám khi chưa xác nhận; nền đỏ khi vượt). Góc dưới phải: camera và khoảng cách.
- 9 bước mẫu, mỗi kiểu mũi tên một bước (8 kiểu thấy trong chuyến ghi thật của bài thử 5, thêm "không rõ").
  Mỗi giây trừ 12 m; hết bước thì sang bước sau.
- Nút: lên/xuống đổi bước; Start tạm dừng.
- Dữ liệu vào là thông điệp `g` (`protocol/messages.md`), cùng dạng điện thoại sẽ gửi.

Cách chạy: `code watch`, rồi Ctrl+F5. Cần xem và chụp màn hình:

1. Có lỗi biên dịch không (code chưa dựng thử).
2. Từng mũi tên có ra đúng hình không (đi thẳng, phải, trái, quay đầu, vòng xuyến, nhập làn, đi tiếp, điểm đến, dấu ?).
3. Các phần có chồng lên nhau không, nhất là tên đường 2 dòng với biển tốc độ và camera.
4. Ký tự "·" giữa giờ đến và quãng còn lại có hiện đúng không.

### Lần chạy 4 (22/12/2026, trình giả lập)

- **Biên dịch và chạy được ngay lần đầu.** Bộ nhớ 18,6 / 763,6 kB.
- Đúng: mũi tên rẽ phải, vành tiến độ, "07:40 · 4,2 km" (dấu "·" hiện đúng), tên đường 2 dòng đủ dấu.
- Lỗi bố cục: số khoảng cách (`FONT_NUMBER_MEDIUM`, chữ số cao khoảng 80 px) đè chân mũi tên; biển tốc độ ở góc dưới trái
  đè dòng 2 của tên đường; chữ "50" (`FONT_SMALL`) to hơn biển.
- Sửa: mũi tên lên cao và nhỏ lại một chút; biển tốc độ chuyển ra giữa mép trái, camera ra giữa mép phải; chữ trong biển
  dùng `FONT_TINY`; tên đường rộng tối đa 70% màn hình.

### Lần chạy 5 (22/12/2026, trình giả lập, 9 bước)

- **Không còn chồng chéo.** Cả 9 mũi tên ra đúng hình; biển tốc độ đủ 3 trạng thái (viền đỏ, viền xám, nền đỏ khi vượt);
  camera và khoảng cách màu vàng ở mép phải; "2,9 km" đúng dấu phẩy; tên dài cắt bằng "…".
- Còn chỉnh: dòng giờ đến (`FONT_SMALL`) hơi rộng so với chỗ hẹp gần đỉnh màn tròn, chữ số đầu sát mép → đổi sang
  `FONT_TINY`; tên có " / " bị ngắt thành "Vành đai 2 /" → bỏ dấu "/" treo ở đầu hoặc cuối dòng.
- Kết luận trên trình giả lập: bố cục đạt. Còn xem trên đồng hồ thật, ngoài trời.
- Lần chạy 6: hai chỉnh sửa trên đã đúng (dòng giờ đến gọn trong màn; "Vành đai 2" / "Đường Láng" không còn dấu "/" treo).

### Lần chạy 7 (23/12/2026)

Bản có chế độ nhận dẫn đường thật từ điện thoại (đăng ký `Communications`) biên dịch và chạy được; khi chưa có
thông điệp, màn vẫn chạy dữ liệu mẫu, chữ "mẫu" ở đáy không đè lên tên đường.

## Còn lại

- [x] Chạy lại trên trình giả lập sau khi sửa xuống dòng.
- [x] Sửa biểu tượng app đúng cỡ: fr965 cần 65×65 (theo cảnh báo của SDK).
- [x] Mũi tên dạng đa giác, có khử răng cưa (chưa dựng thử).
- [x] Bố cục đầy đủ theo spec: giờ đến, mũi tên, vành tiến độ, biển tốc độ (chưa dựng thử).
- [ ] Xem trên đồng hồ thật, ngoài trời: có đọc được trong một lần liếc không.
