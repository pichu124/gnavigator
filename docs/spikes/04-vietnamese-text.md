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

## Còn lại

- [x] Chạy lại trên trình giả lập sau khi sửa xuống dòng.
- [ ] Sửa biểu tượng app đúng cỡ.
- [ ] Mũi tên dạng đa giác, có khử răng cưa.
- [ ] Bố cục đầy đủ theo spec: giờ đến, mũi tên, vành tiến độ, biển tốc độ.
- [ ] Xem trên đồng hồ thật, ngoài trời: có đọc được trong một lần liếc không.
