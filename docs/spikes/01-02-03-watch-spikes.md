# Bài thử 1, 2, 3: app thử trên đồng hồ

Issue: #3 (liên kết), #4 (MapView), #5 (màn hình và rung).

Cả ba bài dùng chung một app Connect IQ riêng trong `watch-spikes/` (tên "gnav thử", id `3fe0abe55e4246d58d9465d17ae41aa9`),
tách khỏi app thật trong `watch/`. Code bài thử là code bỏ đi.

Trên đồng hồ: nút **Lên/Xuống** đổi trang, **Start** làm hành động của trang, **giữ Lên** (menu) đổi chu kỳ
ở trang 3, **Back** thoát.

| Trang | Bài thử | Hiện gì | Start |
|---|---|---|---|
| 1/3 Liên kết | 1 | Số thông điệp nhận, số mất, số thứ tự cuối, độ dài phần đệm, số lần gửi lại thành công/lỗi | Đặt lại bộ đếm |
| 2/3 Bản đồ | 2 | `MapView` quanh Hồ Gươm, tuyến 200 điểm, 20 điểm C1–C20, điểm "Xe" chạy dọc tuyến 3 giây một lần, chữ đè; góc trên là bộ nhớ đang dùng / tổng | - |
| 3/3 Màn hình, rung | 3 | Chu kỳ đánh thức (tắt / 5 / 10 / 30 s), số lần gọi `Attention.backlight`, lỗi nếu có, kiểu rung vừa phát | Phát kiểu rung tiếp theo |

Kiểu rung đang thử: rẽ trái 2 ngắn; rẽ phải 1 dài; quay đầu 3 ngắn; camera dài-ngắn-dài; quá tốc độ 4 rất ngắn.

## Dựng

Như app chính (xem `docs/ci.md`), nhưng mở thư mục `watch-spikes`: `code watch-spikes`, rồi Ctrl+F5.
Code này chưa được dựng lần nào (máy cloud không có SDK Garmin). Nếu báo lỗi, chụp tab Problems gửi Claude.

## Làm gì, ghi lại gì

**Trên trình giả lập (làm được ngay, không cần cáp):**

- Trang 2: bản đồ có hiện đường phố Hà Nội không, tuyến xanh và các ghim có đúng chỗ không, điểm "Xe" có
  chạy không, có treo không. Ghi số bộ nhớ (vd. 85/768 kB) và số "nhịp … ms".
- Trang 3: bấm Start qua 5 kiểu rung (giả lập không rung thật, chỉ xem có lỗi không).

**Trên đồng hồ thật (khi có cáp):** chép `watch-spikes` bản dựng (`.prg`) vào `GARMIN/APPS/`.

- Trang 2: như trên, thêm: bản đồ có hiện không (cần bản đồ Việt Nam đã cài trên đồng hồ), cuộn có giật không.
- Trang 3, đánh thức: để chu kỳ 10 s, hạ tay; màn hình có tự sáng lại mỗi 10 s không; có báo lỗi không.
  Thử thêm: bắt đầu một hoạt động "Đạp xe" có sẵn của đồng hồ, xem màn hình giữ sáng bao lâu.
- Trang 3, rung: đeo đồng hồ, nhờ người khác bấm Start không cho xem màn hình; đoán từng kiểu. Ghi số lần đoán đúng
  trái/phải. Nếu được, thử khi đang chạy xe chậm trong ngõ.
- Trang 1 (cần cả app điện thoại "gnav thử liên kết"):
  1. Trên điện thoại, tải và cài https://github.com/pichu124/gnavigator/releases/download/dev/gnav-linktest.apk
  2. Mở app "gnav thử" trên đồng hồ, để ở trang 1.
  3. Trên điện thoại: **1. Kết nối Garmin Connect** (phải thấy tên đồng hồ và CONNECTED), **2. Đo 10 phút**.
     Để yên 10 phút, đồng hồ để ở trang 1. Giữa chừng, thử tắt Bluetooth điện thoại 30 giây rồi bật lại.
  4. Sau đó bấm **3. Thử kích thước thông điệp**, chờ hết danh sách.
  5. **Xuất kết quả và gửi** tệp zip.

## Kết quả

### Trình giả lập fr965 (22/12/2026)

Lần dựng đầu lỗi vì đặt tên biến là `me` (từ khoá của Monkey C); sửa cùng vài chỗ dễ lỗi khác, lần hai chạy được.
Biểu tượng app phải là 65×65 (SDK cảnh báo khi dùng 70×70).

- **Trang 1 (liên kết):** hiện đúng, chữ Việt đủ dấu; trên trình giả lập không có điện thoại nên mọi bộ đếm bằng 0.
  Cần chạy với đồng hồ thật và app `gnav thử liên kết`.
- **Trang 2 (MapView):** bản đồ Garmin hiện được quanh Hồ Gươm (tên phố tiếng Việt), đường tuyến 200 điểm màu xanh
  và 20 ghim C1–C20 vẽ đúng chỗ. Bộ nhớ app khoảng 50 / 763 kB (màn dẫn đường tự vẽ: 18,6 kB).
  Thời gian xử lý mỗi nhịp đo được 0 ms (chỉ đo phần đặt lại ghim, không đo thời gian vẽ bản đồ).
  Trên trình giả lập chỉ một ô vuông bản đồ quanh hồ có nền, phần còn lại trắng; có thể do dữ liệu bản đồ của
  trình giả lập; cần xem trên đồng hồ thật có bản đồ Việt Nam. Chữ vẽ đè lên bản đồ đọc được; dòng dưới cùng quá rộng
  so với màn tròn (chỉ là chữ thử).
  Chờ thêm thì nền bản đồ phủ kín màn, có ghim "Xe" chạy dọc tuyến (76 nhịp, khoảng 4 phút, bộ nhớ 48 kB ổn định).
  **Không ổn định:** từng mảng nền bản đồ lúc hiện lúc mất. Có thể do mỗi 3 giây app đặt lại toàn bộ 21 ghim rồi vẽ lại,
  bản đồ phải nạp lại ô nền. Trên đồng hồ thật cần xem: có nhấp nháy không; thử đổi nhịp thưa hơn, chỉ cập nhật ghim xe,
  hoặc dùng `MapTrackView`. Đây là một lý do để giữ bản đồ là trang phụ, màn dẫn đường tự vẽ là màn chính.
  Đã thêm: nút Start trên trang 2 đổi chế độ cập nhật 3 s / 10 s / dừng, để xem nhấp nháy có do việc đặt lại ghim.
  **Kết quả (23/12):** ở chế độ "dừng" bản đồ hết nhấp nháy, vậy nhấp nháy do mỗi lần đặt lại ghim (`setMapMarker`)
  bản đồ phải vẽ lại nền. Hướng làm cho app thật: đặt ghim camera một lần khi đổi tuyến, không đặt lại theo nhịp;
  vị trí xe để `MapTrackView` tự vẽ (nó tự hiện vị trí GPS của đồng hồ) thay cho ghim "Xe"; nếu cần ghim động thì
  chỉ cập nhật khi xe đi đủ xa (ví dụ 50 m) và không dày hơn 10 giây một lần. Cần xác nhận lại trên đồng hồ thật.
  Ở chế độ 10 s (đặt lại cả 21 ghim mỗi 10 giây) trình giả lập không thấy nhấp nháy: nhịp 10 giây dùng được.
- **Trang 3 (màn hình, rung):** chạy ổn: Start đổi kiểu rung, Menu đổi chu kỳ đánh thức, số lần đánh thức tăng đều,
  không báo lỗi. Rung và độ sáng thật phải thử trên đồng hồ.

### Đính chính và trang bản đồ trong app thật (23/12)

- Kết luận "nhấp nháy do đặt lại ghim" ở trên là **chưa chắc**: chế độ "dừng" tắt cả việc đặt lại ghim lẫn việc gọi vẽ
  lại (`requestUpdate`), nên chưa tách được nguyên nhân nào. Chỉ chắc rằng cập nhật thưa (10 s) thì không thấy nhấp nháy.
- App `gnavigator` có thêm trang bản đồ (`watch/source/MapPage.mc`, lớp `MapTrackView`): nút xuống để mở, Start đổi mức
  phóng (nửa cạnh 300 / 700 / 1500 m), Xuống/Lên/Back để về màn mũi tên. Vẽ lại tối đa 5 giây một lần hoặc khi đổi bước.
- Khác kế hoạch: vị trí lấy từ GPS của đồng hồ (chỉ bật khi mở trang bản đồ) thay vì từ điện thoại. Lý do: Garmin tự vẽ
  vị trí, không phải đặt lại ghim, và app điện thoại chưa cần quyền vị trí. Đổi lại tốn pin đồng hồ hơn khi mở bản đồ.
- Chưa vẽ camera (toạ độ còn phải rà) và chưa vẽ tuyến (thông báo Google Maps không có hình tuyến).
- Mới kiểm tra cú pháp; chưa biên dịch bằng SDK. Cần xem: có chấm vị trí không, bản đồ có bám theo xe không, có nhấp
  nháy khi vẽ lại 5 giây một lần không.

### Bản đồ Garmin đứng yên trên đường thật; chuyển sang bản đồ tự vẽ (25/12)

- **Trên đường thật, trang bản đồ Garmin (0.3.0) không chạy theo xe.** Nguyên nhân chưa xác nhận được trên máy; hai khả năng:
  trang đó đặt tâm theo GPS của đồng hồ, mà app xin GPS thường, bắt chậm khi ngồi trong ô tô; và trên diễn đàn nhà phát triển
  Garmin có nhiều báo cáo bản đồ có sẵn nạp chậm hoặc đứng hình trong app.
- **Hướng mới (đồng hồ 0.4.0):** `watch/source/LiveMap.mc` tự vẽ bản đồ, xoay theo hướng đi. Điện thoại gửi vị trí mỗi giây và các
  con đường quanh xe (thông điệp `b`), nên không phụ thuộc GPS và bản đồ của đồng hồ. Đây là đổi quyết định 4 trong
  `docs/plan.md` (trước đây chọn không truyền bản đồ sang đồng hồ): một mảnh khoảng 600 điểm, đi qua Bluetooth vừa đủ.
- Bản đồ Garmin giữ làm trang thứ ba, giờ xin GPS nhiều hệ vệ tinh và lấy vị trí của điện thoại khi có.
- **Đã thử trên máy tính** (code đồng hồ dịch sang JavaScript, dữ liệu đường thật, chuyến giả): xe vẽ ra lệch chỗ thật thường dưới
  1 m, 95 % dưới 2 m khi mỗi thông điệp mất 0,45–0,7 giây; khi mất 1,5 giây thì 95 % dưới 25 m, lúc cua lệch nhiều nhất khoảng 85 m.
  Mở app đồng hồ giữa chuyến: bản đồ hiện sau khoảng 7 giây khi kết nối tốt, 30–40 giây khi mỗi thông điệp mất 1,5 giây, lâu nhất 75 giây
  khi còn hỏng 1/10 số lần gửi (160 lượt mô phỏng, lượt nào cũng nhận được).
- **Chạy thật ngày 25/12 (đồng hồ 0.4.0):** bản đồ tự vẽ trôi đều theo xe. Trang bản đồ Garmin chỉ vẽ được nửa màn hình. Cả chuyến
  trung bình hơn 2,5 giây một thông điệp, chậm hơn mức đã giả lập, nên điện thoại 0.5.7 gửi mảnh gọn hơn khi đường truyền chậm.
- **Đồng hồ 0.5.0:** bỏ trang bản đồ Garmin (và quyền GPS trên đồng hồ), thêm mức nhìn rộng 5 km (lớp `2`, điện thoại từ 0.5.8).
- **Đồng hồ 0.6.0 (sau đợt soát của bốn vai):** tự trừ số mét tới chỗ rẽ giữa hai tin và tự rung khi sát chỗ rẽ, vì tin chậm 2,5 giây
  làm số hiện xa hơn thật khoảng 95 m ở 50 km/h. Lúc mở app hiện màn chờ, dữ liệu mẫu chỉ chạy khi bấm nút. Đứt kết nối thì báo ngay,
  rung một lần, làm mờ chỉ dẫn cũ. Giữa chuyến phải bấm Back hai lần mới thoát. Vượt tốc độ: cả vành đỏ và hiện tốc độ. Vòng xuyến vẽ
  đúng lối ra. Đã thử bằng trình thông dịch chạy thẳng mã `.mc` (793 kiểu tin hỏng, 12.000 tin ngẫu nhiên), chưa thử trên đồng hồ thật.
  Hai chỗ rẽ cùng kiểu, cùng tên sát nhau: từ bản 0.7.0 mỗi chỗ rẽ có số riêng (`st`) nên chỗ thứ hai cũng rung. Google Maps dẫn thì từ bản 0.8.13 nhận ra chỗ thứ hai nhờ hướng xe đã quay (cách từ khoảng 20 m, chạy chậm).
- **Đồng hồ 0.7.0, bản đồ mượt hơn:** trước đó trang bản đồ vẽ lại mọi con đường hai lần mỗi giây và hướng chỉ đổi khi có tin. Nay
  `MapPaint.mc` vẽ sẵn bản đồ vào tấm ảnh lớn hơn màn (800, 720 hoặc 640 điểm, tuỳ bộ nhớ), mỗi khung hình chỉ xoay và trượt tấm ảnh;
  `Glide.mc` đẩy xe dọc theo tuyến giữa hai tin và trượt dần về chỗ đúng khi tin tới. Mô phỏng (tin 2,5 giây, 80 km/h, có tuyến): sai chỗ
  ở mức 95% giảm từ 38 m xuống 6 m, sai hướng từ 90 độ xuống 6 độ. Số hình mỗi giây thật phải đo trên đồng hồ.
- **Bản đồ trống khi chạy nhanh (điện thoại 0.8.12):** mảnh cắt sớm và lệch tới trước theo quãng xe chạy trong lúc gửi một tin. Mô phỏng 80 km/h, mức
  250 m: đường dài 4,8 → 0,3% thời gian có phần trống (2,5 giây một tin), 22 → 2,6% (3,5 giây); trong phố 15 → 2,4% và 45 → 11%.
- **Đồng hồ 0.7.1 (kèm điện thoại 0.8.13), mô phỏng:** đứng yên thì không rung sát, xe chạy mới rung: đèn đỏ với Google Maps, chỗ rẽ sau 60 m, GPS nhiễu
  10 m: rung lặp 24 → 1 trên 64 chuyến. Ra khỏi hầm mà tin rung bị rơi: không rung đúng lúc 130 → 14 trên 480 chuyến (tính ngược lần rung đoán có sớm quá
  không). Xe chạy quá nhanh để kịp rẽ thì vẽ đi thẳng: sai chỗ ở mức 95% lúc đi thẳng qua chỗ rẽ (40–80 km/h, 2,5 giây một tin) 44–66 m → 6–15 m.
- **Đồng hồ báo mức nhìn (0.7.1):** điện thoại dồn lượt cho lớp đang xem, mỗi khối vẽ được ngay khi tới. Mô phỏng 80 km/h, đường dài, mức 450 m: số km đường
  trên màn 3,1 → 5,3 (2,5 giây một tin) và 2,9 → 4,4 (3,5 giây), phần trống gần như giữ nguyên.
- **Bản đồ theo tuyến (điện thoại 0.8.14, đồng hồ 0.7.2):** mảnh đặt dọc tuyến sắp đi. Mô phỏng 80 km/h trong phố, có phanh ở chỗ rẽ, 3,5 giây một tin, mức 250 m:
  màn có phần trống 7,4 → 3,4% thời gian. Camera trong 600 m mà đồng hồ chưa có: 18 → 4% (3,5 giây), 16 → 0,4% (2,5 giây).
- **Trang đo (giữ Lên ở trang bản đồ):** số hình mỗi giây, thời gian vẽ, và so hai đường truyền: đồng hồ tự tải từ máy chủ nhỏ trên điện
  thoại (`127.0.0.1`, cách G Navigation dùng) với tin nhắn như hiện nay. Kết quả tự gửi sang phần kiểm tra của app điện thoại.
- **Chưa đo trên đồng hồ thật:** tốc độ vẽ, pin, và màn hình tự tắt khi hạ tay.

## Thử dẫn đường thật (khi có cáp)

App điện thoại `gnavigator` 0.1.0 đã nối thông: đọc thông báo Google Maps, đổi ảnh mũi tên thành kiểu bước, gửi
thông điệp `g` sang app `gnavigator` trên đồng hồ (protocol/messages.md). Đồng hồ bỏ dữ liệu mẫu khi nhận thông điệp
đầu tiên. Đây cũng là phép thử thật cho bài thử 1 (độ trễ, mất thông điệp khi tắt màn hình điện thoại).

1. Cài app `gnavigator` lên đồng hồ (cáp, hoặc bản .prg từ VS Code).
2. Cài gnavigator.apk (bản `dev`), bấm nút 1 cho phép đọc thông báo, nút 2 tìm đồng hồ, nút 3 gửi thử:
   đồng hồ phải chuyển sang "Thử kết nối".
   Đã thử 23/12 (app điện thoại 0.1.2, chưa cài app đồng hồ): Garmin Connect có, Connect IQ sẵn sàng, đồng hồ
   Forerunner 965 CONNECTED, app trên đồng hồ "chưa cài"; gửi thử báo `FAILURE_DURING_TRANSFER` (đúng như dự đoán
   khi chưa có app nhận).
   **23/12, đồng hồ thật:** app `gnavigator` cài qua Connect IQ Store dạng beta (không cần cáp; trang nhà phát triển
   nay ở apps-developer.garmin.com, tích "Beta App", file `.iq` từ VS Code "Monkey C: Export Project"). Điện thoại báo
   "đã cài (bản 1)"; nút gửi thử → đồng hồ chuyển từ dữ liệu mẫu sang "Thử kết nối", 250 m, rẽ phải. Chữ và mũi tên
   đọc rõ trong nhà.
   **23/12, Google Maps thật (ngồi yên):** thông báo thật tới đồng hồ ("R 700 m Huỳnh Thúc Kháng"; 5 bước đọc được,
   7 thông điệp gửi). Khi đứng yên Google Maps không cập nhật thông báo nên đồng hồ báo "Mất tín hiệu 35 s".
   Sửa ở app 0.1.4: điện thoại nhắc lại bước hiện tại sau mỗi 8 giây im lặng.
   **23/12, cảnh báo tốc độ trên đồng hồ thật ("Chạy thử tại chỗ", ngồi nhà):** biển tốc độ hiện, chuyển đỏ khi vượt;
   đồng hồ chậm hơn điện thoại khoảng 1 giây. Lúc đầu không rung vì đồng hồ để Sound & Vibe → Alert Vibration = Off;
   bật lên thì rung. `Attention.vibrate` không báo lỗi gì khi cài đặt này tắt.
3. Mở Google Maps, bắt đầu dẫn đường; xem đồng hồ có đổi bước kịp lúc không; tắt màn hình điện thoại một lúc.
