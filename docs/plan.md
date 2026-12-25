# Kế hoạch xây dựng app dẫn đường cho Garmin Forerunner 965

2026-12-20 · Binh Le

## Tóm tắt và chỉ dẫn cho phiên Claude Code

Sản phẩm là một app Android và một app Connect IQ cho Garmin Forerunner 965, dùng cá nhân tại Hà Nội, đưa dẫn đường và cảnh báo giao thông lên cổ tay. Tài liệu này là bản thiết kế và lộ trình; việc đầu tiên phải làm là Giai đoạn 0.

Điện thoại xử lý mọi thứ: nguồn dẫn đường, vị trí, dữ liệu camera và tốc độ. Đồng hồ chỉ hiển thị, rung và nhận nút bấm. Khi đi xe máy, đồng hồ là màn hình chính. Khi đi ô tô, app chạy nền, báo bằng giọng nói và rung đồng hồ.

**Quy tắc làm việc cho phiên Claude Code**

1. Bắt đầu bằng Giai đoạn 0. Không viết code sản phẩm trước khi qua cổng quyết định.
2. Sau cổng quyết định, viết một kế hoạch triển khai riêng cho từng giai đoạn, lưu ở `docs/superpowers/plans/` (dùng `superpowers:writing-plans` nếu phiên có skill này). Tài liệu này là spec đi kèm mọi kế hoạch đó.
3. Chi tiết nào ghi “cần kiểm tra” thì đối chiếu tài liệu hiện hành của nhà cung cấp trước khi dùng.
4. Tuân thủ các nguyên tắc ở mục Dữ liệu. Không tải hàng loạt từ API thương mại. Khoá API không nằm trong repo.
5. Việc cần Bình làm bằng tay (cắm cáp, cài app, chạy thử ngoài đường, đăng ký tài khoản) gom thành một danh sách và hỏi một lần cho mỗi giai đoạn.
6. Ghi kết quả từng bài thử vào `docs/spikes/`, từng quyết định vào `docs/decisions.md`.
7. Dùng một repo GitHub riêng; theo dõi việc bằng GitHub issues qua `gh`.

**Bố cục repo đề xuất**

| Thư mục | Nội dung |
|---|---|
| `android/` | App Android (Kotlin) |
| `watch/` | App đồng hồ (Monkey C, thiết bị `fr965`) |
| `tools/` | Công cụ dựng dữ liệu (Python) |
| `data/` | Dữ liệu thô có ghi nguồn: danh sách camera, bảng ghi đè tốc độ |
| `protocol/` | Mô tả thông điệp điện thoại–đồng hồ và bộ mẫu kiểm thử |
| `docs/` | Tài liệu này, báo cáo bài thử, quyết định, kế hoạch từng giai đoạn |

## Mục tiêu và phạm vi

App chỉ đáng làm nếu vượt [app Google Maps chính thức trên Garmin](https://www.androidauthority.com/garmin-google-maps-app-3575661/) ở những điểm người chạy xe tại Hà Nội cần. App chính thức miễn phí, chỉ dẫn từng lượt rẽ, xem được ba lượt rẽ kế tiếp và rung báo trước khi rẽ. Sáu tiêu chí dưới đây là thước đo nghiệm thu của cả dự án.

| # | Tiêu chí | Cách đo |
|---|---|---|
| 1 | Đọc được lượt rẽ kế tiếp trong một lần liếc | Mũi tên, khoảng cách và tên đường có dấu đọc được trong khoảng 1 giây khi đang chạy |
| 2 | Biết hướng rẽ mà không cần nhìn | Mỗi loại lượt rẽ có một kiểu rung riêng; Bình phân biệt đúng trái và phải khi chạy thử |
| 3 | Được báo camera phạt nguội và khi vượt tốc độ | Biết trước camera trên đường đang đi; báo quá tốc độ theo giới hạn của đoạn đường |
| 4 | Biết kẹt xe hoặc trễ giờ đến mà không mở điện thoại | Đồng hồ báo khi giờ đến trễ thêm; tô màu kẹt xe trên tuyến nếu nguồn dẫn đường cho phép |
| 5 | Xem được bản đồ quanh mình trên cổ tay | Trang bản đồ Garmin có vị trí hiện tại, camera gần đó, và đường tuyến nếu nguồn cho phép |
| 6 | Chi phí vận hành 0 đồng | Cấu hình mặc định không có khoản phí định kỳ nào |

**Người dùng và thiết bị.** Một người dùng là Bình, tại Hà Nội. Đồng hồ là Garmin Forerunner 965: màn AMOLED tròn 454×454, Connect IQ API 5.2 ([bảng thiết bị của Garmin](https://developer.garmin.com/connect-iq/compatible-devices/)). Điện thoại chạy Android. Giao diện app và giọng đọc bằng tiếng Việt.

**Hai chế độ.**

- Xe máy: đồng hồ là màn hình chính, điện thoại nằm trong túi.
- Ô tô: app Google Maps trên điện thoại vẫn là màn hình chính như thường lệ. App này chạy nền, đọc cảnh báo camera và tốc độ bằng giọng tiếng Việt, đồng thời rung đồng hồ.

**Không làm.**

- iPhone, các mẫu đồng hồ khác, phát hành lên cửa hàng ứng dụng.
- Máy chủ riêng, tự dựng bộ tìm đường.
- Tự làm tìm kiếm địa điểm: điểm đến được chọn trong app bản đồ sẵn có.
- Dữ liệu ngoài Hà Nội ở giai đoạn này.

**Phải tránh.**

- Tính năng chỉ chạy được khi vi phạm điều khoản của một nhà cung cấp.
- Thao tác nhiều hơn một lần bấm nút khi xe đang chạy.
- Cảnh báo dày hoặc sai đến mức người dùng bỏ qua cả cảnh báo đúng.

## Quyết định đã chốt và việc còn mở

Mười quyết định dưới đây đã thống nhất; còn một quyết định lớn về nguồn dẫn đường, sẽ chốt ở cổng sau Giai đoạn 0.

**Đã chốt**

| # | Quyết định | Lý do |
|---|---|---|
| 1 | Chỉ làm cho Forerunner 965 và Android, dùng cá nhân, Hà Nội trước | Một người dùng, một thiết bị |
| 2 | Xe máy: đồng hồ là màn hình chính | Điện thoại nằm trong túi khi chạy xe |
| 3 | Ô tô: Google Maps trên điện thoại vẫn là màn hình chính; app này thêm giọng đọc và rung (đề xuất của người soạn) | Không phải làm màn hình bản đồ riêng trên điện thoại |
| 4 | Trên đồng hồ, màn dẫn đường tự vẽ là màn chính; bản đồ Garmin là trang phụ | Kiểm soát được độ dễ đọc. Từ 25/12 có thêm bản đồ tự vẽ chạy theo xe, vì bản đồ Garmin đứng yên trên đường thật ([ghi chép](spikes/01-02-03-watch-spikes.md)) |
| 5 | Không dựng máy chủ, không tự vận hành bộ tìm đường | Quá nặng cho một app dùng cá nhân |
| 6 | Mục tiêu 0 đồng; không dùng Vietmap Live Pro | Đã trả tiền cho app đó thì không cần tự làm |
| 7 | Camera lấy từ thông báo vị trí của Công an Hà Nội, điểm tự đánh dấu và OpenStreetMap | Nguồn công khai và dữ liệu tự ghi nhận, lưu lâu dài được |
| 8 | Giới hạn tốc độ theo thứ tự: Bình xác nhận, OpenStreetMap, mặc định theo loại đường | Không phụ thuộc dữ liệu thương mại |
| 9 | API thương mại chỉ dùng như dịch vụ theo chuyến; không tải trước cả thành phố; không chép giá trị vào bộ dữ liệu riêng | [Điều khoản HERE bản 2020](https://legal.here.com/terms/here-platform/terms-2020) cấm lưu quá 30 ngày và cấm tạo cơ sở dữ liệu phái sinh; kiểm tra bản hiện hành |
| 10 | Điện thoại là bộ xử lý, đồng hồ là thiết bị hiển thị (đề xuất của người soạn) | Ít code Monkey C, dễ kiểm thử bằng phát lại |

**Google Routes API bị loại**

Phương án từng bàn là tự lấy tuyến từ Google Routes API rồi vẽ lên bản đồ Garmin. Phương án này không dùng được vì hai văn bản của Google:

- [Chính sách Routes API](https://developers.google.com/maps/documentation/routes/policies): kết quả hiển thị trên bản đồ thì phải là bản đồ Google.
- [Điều khoản Google Maps Platform](https://cloud.google.com/maps-platform/terms), mục 3.2.3: không dùng dịch vụ cùng bản đồ không phải của Google; không tạo sản phẩm thay thế tính năng của app Google Maps, với ví dụ là dẫn đường thời gian thực; không dùng nội dung với dịch vụ chuyển văn bản thành giọng nói.

**Quyết định còn mở: nguồn dẫn đường cho xe máy**

| Nguồn | Điểm mạnh | Điểm yếu | Điều khoản |
|---|---|---|---|
| A. Đọc thông báo dẫn đường của app Google Maps | Tuyến và giao thông của Google; không cần khoá API; làm nhanh | Không có hình tuyến; hỏng khi Google đổi định dạng thông báo, như đã xảy ra với [Live Updates](https://gadgetbridge.org/basics/integrations/navigation/) | [Điều khoản người dùng Google Maps](https://www.google.com/intl/vi/help/terms_maps/) cấm dùng Google Maps cùng sản phẩm của bên khác cho dẫn đường thời gian thực, trừ tính năng Google cung cấp như Android Auto. Các app cùng loại, ví dụ Gadgetbridge, đang làm theo cách này |
| B. OsmAnd, qua API dành cho app khác | Mã nguồn mở, miễn phí, chạy offline | Tuyến theo OpenStreetMap; không có giao thông trực tiếp | API sinh ra để tích hợp; cần kiểm tra các trường trả về và hồ sơ xe máy |
| C. [HERE Routing API v8](https://docs.here.com/routing/docs/scooter-routing) | Có chế độ `scooter` và `car`; tốc độ giao thông theo đoạn; [1.000 yêu cầu miễn phí mỗi ngày](https://developers.here.com/plans) | Chất lượng tuyến ở Hà Nội chưa biết; phải tự làm bám tuyến và tính lại | Gói miễn phí loại trừ nhóm “Asset Management”, trong đó có cảnh báo an toàn cho tài xế; phải đọc định nghĩa và điều khoản hiện hành |
| D. [Vietmap Route API v4](https://maps.vietmap.vn/docs/map-api/route-version/route-v4/) | Dữ liệu Việt Nam; có `motorcycle` và `car`; mức kẹt xe theo đoạn; tránh khu vực cấm theo giờ | Trả phí sau [60.000 lượt dùng thử](https://maps.vietmap.vn/docs/map-api/overview/); phải tự làm bám tuyến | Chưa đọc được điều khoản; đọc khi đăng ký |

Cả bốn nguồn đi qua cùng giao diện `GuidanceSource`, nên đổi nguồn chỉ là thay một lớp. Giai đoạn 0 thử cả bốn; Bình chốt ở cổng quyết định.

Các nhận định về điều khoản là cách người soạn đọc văn bản công khai tại ngày lập tài liệu, không phải ý kiến pháp lý.

**Chờ kết quả bài thử**

- Cách giữ màn hình sáng và kiểu rung (bài thử 3).
- Có dùng HERE để đối chiếu giới hạn tốc độ hay không (bài thử 6 và 7).
- Ngưỡng hao pin chấp nhận được (đo ở Giai đoạn 1).

## Kiến trúc

Điện thoại xử lý mọi thứ; đồng hồ hiển thị, rung và nhận nút bấm. Mọi nguồn dẫn đường đi qua một giao diện chung, còn lớp an toàn chạy độc lập với nguồn dẫn đường.

```mermaid
flowchart LR
  subgraph IN[Đầu vào]
    SRC["Nguồn dẫn đường<br/>thông báo Google Maps,<br/>OsmAnd hoặc API tuyến"]
    GPS["GPS điện thoại<br/>vị trí và tốc độ"]
    DATA["Dữ liệu Hà Nội<br/>camera, tốc độ,<br/>đường cấm theo loại xe"]
    TOOLS["Công cụ dữ liệu<br/>OSM, danh sách camera,<br/>quy tắc tốc độ"]
  end
  subgraph PHONE[App Android]
    GE["Bộ dẫn đường<br/>lượt rẽ, khoảng cách, tên đường"]
    SAFE["Lớp an toàn<br/>khớp đường, camera, quá tốc độ,<br/>giọng đọc khi đi ô tô"]
    REC["Ghi và phát lại chuyến đi"]
    LINK["Liên kết đồng hồ<br/>chỉ gửi thông điệp mới nhất"]
  end
  subgraph WATCH[App đồng hồ FR965]
    VIEW["Màn dẫn đường"]
    MAP["Trang bản đồ"]
    HAP["Rung và cảnh báo"]
    MARK["Nút đánh dấu"]
  end
  SRC --> GE
  GPS --> GE
  GPS --> SAFE
  DATA --> SAFE
  TOOLS --> DATA
  GE --> LINK
  SAFE --> LINK
  LINK <-->|Bluetooth qua Garmin Connect| WATCH
```

Nguồn dẫn đường, GPS và dữ liệu Hà Nội đi vào điện thoại; điện thoại chỉ gửi sang đồng hồ những gì cần hiển thị. Dữ liệu Hà Nội được dựng sẵn trên máy tính rồi nạp vào app.

### App Android (Kotlin)

| Thành phần | Trách nhiệm |
|---|---|
| `guidance` | Giao diện `GuidanceSource` phát ra `GuidanceState`: loại lượt rẽ, mét tới lượt rẽ, tên đường, giờ đến, quãng còn lại. Mỗi nguồn dẫn đường là một lớp cài đặt. Nguồn dùng API tuyến có thêm bộ bám tuyến: khớp vị trí vào tuyến, phát hiện đi lệch, tính lại |
| `safety` | Khớp vị trí vào đoạn đường, xác định giới hạn tốc độ, phát cảnh báo camera, quá tốc độ và đường cấm theo loại xe. Không cần biết điểm đến |
| `data` | `hanoi.db` chỉ đọc, dựng sẵn bằng công cụ dữ liệu. `user.db` chứa điểm tự đánh dấu và xác nhận của Bình, tách riêng để dựng lại `hanoi.db` không làm mất |
| `link` | Gửi và nhận thông điệp với đồng hồ qua Connect IQ Mobile SDK. Giao diện `Transport` cho phép thay bằng bản giả khi kiểm thử |
| `voice` | Đọc cảnh báo bằng giọng tiếng Việt của Android khi ở chế độ ô tô |
| `record` | Ghi chuyến đi ra tệp và phát lại đúng nhịp: vị trí, thông báo thô, thông điệp, nút bấm |
| `ui` | Chọn chế độ và loại xe, trạng thái kết nối, cài đặt, danh sách “cần kiểm tra”, phát lại chuyến đi |

App chạy như một dịch vụ tiền cảnh có thông báo thường trực. Vị trí và tốc độ lấy từ GPS của điện thoại. Với nguồn dùng API tuyến, điểm đến nhận qua nút Chia sẻ của app bản đồ hoặc từ danh sách điểm đã lưu; app không có ô tìm kiếm riêng.

### App đồng hồ (Monkey C, thiết bị `fr965`)

| Thành phần | Trách nhiệm |
|---|---|
| Màn dẫn đường | Tự vẽ: mũi tên lớn, khoảng cách bằng số lớn, tên đường có dấu, giờ đến; biển giới hạn tốc độ và biểu tượng camera ở góc |
| Trang bản đồ | `LiveMap` tự vẽ các con đường quanh xe, chạy theo xe. Trang phụ: lớp [`WatchUi.MapView`](https://developer.garmin.com/connect-iq/api-docs/Toybox/WatchUi/MapView.html) của Garmin: vị trí hiện tại, điểm camera gần đó, đường tuyến nếu nguồn cho phép |
| Cảnh báo | Lớp phủ cho camera, quá tốc độ, đường cấm, mất kết nối |
| Rung | Mỗi sự kiện một kiểu rung |
| Nút đánh dấu | Một lần bấm để lưu camera; chọn nhanh giá trị biển tốc độ |
| Liên kết | Nhận và gửi thông điệp với điện thoại |

Đồng hồ không tự tính gì về tuyến đường và không bật GPS riêng. Khi mất kết nối, đồng hồ giữ chỉ dẫn cuối và báo mất kết nối.

### Màn dẫn đường

- Nền đen, một màu nhấn, chữ số lớn.
- Từ trên xuống: giờ đến và quãng còn lại; mũi tên; khoảng cách tới lượt rẽ; tên đường tối đa hai dòng.
- Vành ngoài màn hình là thanh tiến độ tới lượt rẽ kế tiếp.
- Biển giới hạn tốc độ ở góc dưới trái, đổi màu khi vượt; nhạt hơn khi giới hạn là giá trị mặc định chưa xác nhận.

Màn AMOLED tự tắt sau thời gian chờ, và [tài liệu Garmin](https://developer.garmin.com/connect-iq/api-docs/Toybox/Attention.html) ghi app không giữ sáng liên tục quá khoảng một phút được. Vì vậy rung là kênh chính; màn hình được đánh thức quanh mỗi sự kiện. Chính sách cụ thể chốt sau bài thử 3.

### Kiểu rung khởi điểm

| Sự kiện | Kiểu rung |
|---|---|
| Sắp rẽ trái | 2 nhịp ngắn |
| Sắp rẽ phải | 3 nhịp ngắn |
| Quay đầu | 1 dài rồi 2 ngắn |
| Vòng xuyến | 4 nhịp ngắn |
| Đến nơi | 1 nhịp rất dài |
| Camera đo tốc độ phía trước | 1 nhịp dài |
| Đang vượt tốc độ | 2 nhịp dài, nhắc lại khi còn vượt |
| Sắp vào đường cấm loại xe đang đi | 3 nhịp dài |

Mỗi lượt rẽ báo hai lần, báo trước và báo tại chỗ; khoảng cách báo chỉnh được và chốt sau chạy thử. Một lần gọi rung nhận tối đa 8 đoạn, và tài liệu Garmin ghi dòng Forerunner luôn rung cùng một cường độ. Các kiểu rung vì thế chỉ khác nhau về số nhịp và độ dài.

### Giao thức điện thoại–đồng hồ

Thông điệp là từ điển khoá ngắn, có số phiên bản. Hàng đợi chỉ giữ bản mới nhất của mỗi loại, nên thông điệp cũ không đến sau thông điệp mới.

| Loại | Chiều | Nội dung | Khi nào gửi |
|---|---|---|---|
| `g` dẫn đường | điện thoại → đồng hồ | mã lượt rẽ, mét tới lượt rẽ, tên đường, giờ đến, quãng còn lại | khi đổi; tối đa 1 lần mỗi giây khi gần lượt rẽ |
| `s` tốc độ | điện thoại → đồng hồ | giới hạn hiện tại, độ tin cậy, đang vượt hay không | khi đổi |
| `a` cảnh báo | điện thoại → đồng hồ | loại, khoảng cách, kiểu rung | khi phát sinh |
| `r` tuyến | điện thoại → đồng hồ | đường tuyến đã rút gọn, chia khối, mức kẹt xe theo đoạn | khi có tuyến mới; chỉ với nguồn có hình tuyến |
| `p` điểm | điện thoại → đồng hồ | camera gần vị trí hiện tại | khi vào vùng mới |
| `b` bản đồ | điện thoại → đồng hồ | các con đường quanh xe, chia khối | khi xe đi đủ xa; vị trí và hướng đi nằm trong `s`, khoảng mỗi giây |
| `hi` lời chào | đồng hồ → điện thoại | app đồng hồ vừa mở, xin gửi lại từ đầu | khi mở app |
| `m` đánh dấu | đồng hồ → điện thoại | loại, giá trị, thời điểm bấm | khi bấm |
| `c` lệnh | đồng hồ → điện thoại | đổi chế độ, trang đang mở, bỏ qua cảnh báo | khi bấm |
| `h` giữ kết nối | hai chiều | phiên bản giao thức, pin | 30 giây một lần |

Điểm đánh dấu lấy vị trí của điện thoại tại thời điểm bấm ghi trong thông điệp, nên đồng hồ không cần GPS.

## Dữ liệu và nguyên tắc sử dụng

Bộ dữ liệu Hà Nội chỉ gồm thứ Bình tự ghi nhận, thông tin công khai của nhà nước và OpenStreetMap. API thương mại chỉ được dùng như dịch vụ theo chuyến.

| Dữ liệu | Nguồn | Quyền lưu | Cập nhật |
|---|---|---|---|
| Camera xử lý vi phạm | Thông báo vị trí của Công an TP Hà Nội, báo chí đăng lại dưới dạng ảnh | Thông tin công khai; lưu lâu dài, ghi nguồn và ngày | Mỗi đợt công bố |
| Camera và biển báo tự đánh dấu | Nút bấm trên đồng hồ | Của Bình | Liên tục |
| Mạng đường, tên đường, một chiều, đường cấm theo loại xe | OpenStreetMap, bản trích Việt Nam cắt theo Hà Nội | Giấy phép ODbL: lưu và sửa tự do, ghi nguồn; chỉ phải chia sẻ lại khi phát hành công khai | Dựng lại hằng tháng |
| Giới hạn tốc độ | Bình xác nhận, rồi thẻ `maxspeed` của OpenStreetMap, rồi mặc định theo loại đường | Như hai dòng trên | Theo từng nguồn |
| Tuyến đường và giao thông | Nguồn dẫn đường được chọn | Chỉ dùng trong chuyến đi | Mỗi chuyến |
| Giới hạn tốc độ để đối chiếu | HERE, nếu qua được kiểm tra điều khoản | Không chép giá trị; bộ nhớ đệm theo chuyến tự xoá sau 30 ngày | Mỗi chuyến |

**Quy tắc bắt buộc**

1. Mỗi bản ghi có `source`, `source_date` và `confidence`.
2. Không gọi API thương mại để quét hoặc tải trước dữ liệu theo vùng. Chỉ gọi cho chuyến đang đi, hoặc cho mẫu đánh giá vài trăm lượt.
3. Giá trị lấy từ API thương mại không được ghi vào `hanoi.db` hay `user.db`. Khi lệch với dữ liệu của mình, chỉ đặt cờ “cần kiểm tra”; giá trị chỉ đổi khi Bình xác nhận trên đường hoặc theo nguồn công khai.
4. Không dùng bộ định vị địa chỉ thương mại để lấy toạ độ camera. Toạ độ nút giao tính từ hình học đường của OpenStreetMap.
5. Khoá API nằm ngoài repo; code đặt trần số lượt gọi mỗi ngày.

**Camera ở Hà Nội**

- Đợt 1: [1.837 camera AI tại gần 280 điểm và nút giao](https://tuoitre.vn/ha-noi-cong-bo-vi-tri-lap-1-837-camera-ai-phat-nguoi-sap-lap-them-2-460-chiec-20260401230524265.htm); vị trí được công bố tối 1/4/2026, báo đăng lại bằng ảnh.
- Đợt 2: [2.460 camera tại 238 nút giao và 38 vị trí khác](https://vietnamnet.vn/ha-noi-du-kien-lap-hon-20-000-camera-ai-tren-993-tuyen-pho-noi-do-2535456.html), trong đó 1.107 camera xử lý vi phạm và 30 camera đo tốc độ; số còn lại để đếm lưu lượng, nhận diện nguồn–đích và quay quét.
- Kế hoạch tiếp theo, cũng theo bài trên: 20.155 camera AI trên 993 tuyến phố chính nội đô.

Hai hệ quả cho thiết kế:

1. Danh sách công bố là ảnh. Bước nhập liệu gồm: chép ảnh thành CSV trong `data/cameras/`, định vị nút giao bằng OpenStreetMap, rà tay các dòng không khớp. Mỗi bản ghi mang loại camera nếu nguồn có nêu.
2. Khi camera phủ gần hết các tuyến chính, rung cho từng camera sẽ thành nhiễu. Mặc định: camera xử lý vi phạm chỉ hiện biểu tượng trên màn hình; chỉ rung với camera đo tốc độ, hoặc khi đang vượt tốc độ trên đoạn có camera. Mô hình dữ liệu có cả camera dạng điểm và dạng cả tuyến phố.

**Giới hạn tốc độ mặc định**

Theo [Thông tư 38/2024/TT-BGTVT](https://thuvienphapluat.vn/phap-luat/toc-do-toi-da-cho-phep-trong-khu-vuc-dong-dan-cu-toc-do-toi-da-ngoai-khu-dan-cu-bien-bao-khu-dan-cu-729542-203093.html), trong khu đông dân cư tốc độ tối đa là 60 km/h với đường đôi và đường một chiều từ hai làn xe cơ giới, 50 km/h với đường hai chiều và đường một chiều một làn. Xe gắn máy tối đa 40 km/h. Ngoài khu đông dân cư, ô tô con là 90 và 80 km/h, xe mô tô là 70 và 60 km/h theo cùng hai nhóm đường.

- Nội thành Hà Nội coi là khu đông dân cư khi chưa có dữ liệu khác.
- Đường đôi nhận biết từ hình học OpenStreetMap.
- Các trục có biển riêng (đường trên cao, đại lộ, cầu lớn) nằm trong `data/speed_overrides.csv`, chỉ gồm giá trị Bình đã xác nhận.
- App có cài đặt loại xe: ô tô con, xe mô tô, xe gắn máy. Bình dùng ô tô con và xe mô tô (trên 50 cc), nên hai chế độ cần thử là ô tô con và xe mô tô; xe gắn máy giữ trong quy tắc nhưng không ưu tiên thử.
- Phiên Claude Code đọc nguyên văn thông tư trước khi mã hoá quy tắc.

**Cấu trúc dữ liệu**

| Bảng | Tệp | Cột chính |
|---|---|---|
| `road_segment` | `hanoi.db` | mã đường OSM, hình học, tên, cấp đường, một chiều, đường đôi, cấm xe máy, cấm ô tô, `maxspeed` của OSM, tốc độ mặc định |
| `camera_site` | `hanoi.db` | dạng điểm hay tuyến, hình học, loại, hướng nếu biết, nguồn, ngày nguồn |
| `user_mark` | `user.db` | loại, toạ độ, giá trị, hướng đi, thời điểm |
| `speed_confirmation` | `user.db` | đoạn đường, giá trị, thời điểm |
| `needs_check` | `user.db` | đoạn đường, lý do, ngày hết hạn |

`road_segment` và `camera_site` có chỉ mục không gian R-Tree của SQLite.

## Giai đoạn 0: thử nghiệm và cổng quyết định

Bảy bài thử trả lời những câu hỏi quyết định thiết kế. Mỗi bài cho ra một báo cáo ngắn trong `docs/spikes/`; code của bài thử là code bỏ đi, không cần kiểm thử tự động.

| # | Câu hỏi | Cách thử | Đạt khi |
|---|---|---|---|
| 1 | Điện thoại và đồng hồ trao đổi thông điệp có đủ nhanh và ổn định không? | App Android tối thiểu và app đồng hồ chép thẳng vào máy; gửi 1 thông điệp mỗi giây trong 10 phút, cả hai chiều; đo độ trễ, kích thước tối đa, số lần đứt | Trễ trung vị dưới 1 giây; thông điệp mới nhất luôn đến; tự nối lại sau khi đứt |
| 2 | `MapView` trên FR965 làm được gì? | Hiện bản đồ quanh một điểm ở Hà Nội, vẽ đường tuyến 200 điểm và 20 điểm đánh dấu, cập nhật vị trí vài giây một lần, vẽ chữ đè lên trên; thử cả lớp con `MapTrackView` | Bản đồ Hà Nội hiện đủ đường; cập nhật không treo máy; không vượt bộ nhớ |
| 3 | Giữ màn hình và rung thế nào khi đang chạy xe? | Đo thời gian màn sáng và khả năng đánh thức bằng `Attention.backlight` từ bộ hẹn giờ; thử xem một phiên ghi hoạt động có giữ màn sáng theo cài đặt hiển thị trong hoạt động không; thử chuỗi nhịp rung trong một lần gọi và bằng bộ hẹn giờ | Chọn được một chính sách đánh thức; Bình phân biệt được trái và phải bằng rung khi chạy thử |
| 4 | Chữ Việt và hình vẽ có đạt không? | Vẽ màn dẫn đường mẫu với tên đường dài có dấu, mũi tên dạng đa giác, bật khử răng cưa | Tên “Nguyễn Thị Minh Khai” hiện đủ dấu ở cỡ chữ lớn; nếu không thì nhúng phông bitmap có bảng chữ tiếng Việt |
| 5 | Đọc thông báo Google Maps có đủ tin cậy không? | Ghi toàn bộ nội dung thông báo dẫn đường trong hai chuyến (xe máy, ô tô), giao diện tiếng Việt; tách khoảng cách, tên đường, giờ đến; phân loại mũi tên theo ảnh biểu tượng; kiểm tra ảnh hưởng của Live Updates | Phân loại đúng lượt rẽ trên 95% bản ghi; cập nhật đủ dày quanh lượt rẽ |
| 6 | Nguồn dẫn đường thay thế có dùng được ở Hà Nội không? | Với 10 cặp điểm đi–đến quen của Bình, lấy tuyến từ OsmAnd, HERE (`transportMode=scooter` và `car`) và Vietmap (`vehicle=motorcycle` và `car`); so với tuyến app Google Maps đề xuất cùng lúc; đọc điều khoản hiện hành của HERE và Vietmap | Bình chấm ít nhất 8 trên 10 tuyến là đi được và hợp lý; điều khoản không cấm cách dùng dự kiến |
| 7 | Dữ liệu miễn phí phủ đến đâu? | Đo tỉ lệ đường chính ở Hà Nội có `maxspeed` trong OpenStreetMap và số camera đã gắn thẻ; nhập thử một đợt danh sách camera; so 200 đoạn ngẫu nhiên với HERE nếu điều khoản cho phép | Có số liệu để quyết định: mặc định theo loại đường đã đủ chưa, có cần HERE không |

Các ngưỡng trong cột “Đạt khi” là đề xuất khởi điểm; nếu một bài không đạt, báo cáo nêu phương án thay thế. Với bài 1, phương án thay thế cần thử là để đồng hồ gọi `Communications.makeWebRequest` tới một máy chủ cục bộ trên điện thoại.

**Điều cần đọc trong điều khoản ở bài thử 6**

- Có được dùng kết quả tìm đường cho dẫn đường từng lượt rẽ trong một app cá nhân không.
- Có được vẽ đường tuyến lên bản đồ không phải của nhà cung cấp, ở đây là bản đồ Garmin, không.
- Thời hạn được lưu kết quả.
- Với HERE: định nghĩa “Asset Management” và “Safety Enhancement Alerts” trong phần loại trừ của gói miễn phí; nhóm giá của chế độ `scooter`; tên thuộc tính giới hạn tốc độ trong `spans`.

**Việc Bình làm trong giai đoạn này**

- Chép app thử vào đồng hồ và cài app thử lên điện thoại.
- Đi hai chuyến có bật ghi thông báo: một bằng xe máy, một bằng ô tô.
- Chấm 10 tuyến của bài thử 6.
- Kiểm chứng giới hạn tốc độ của khoảng 20 đoạn đường ngoài thực tế cho bài thử 7.

**Cổng quyết định**

Sau bảy bài thử, phiên Claude Code viết một trang tổng hợp kèm khuyến nghị. Bình chốt ba việc:

1. Nguồn dẫn đường cho xe máy.
2. Chính sách màn hình và kiểu rung.
3. Có dùng HERE để đối chiếu giới hạn tốc độ hay không.

Nếu chưa chốt được nguồn dẫn đường, làm Giai đoạn 2 trước: lớp an toàn không phụ thuộc nguồn dẫn đường.

## Các giai đoạn xây dựng

Sau cổng quyết định là bốn giai đoạn; mỗi giai đoạn kết thúc bằng một lần chạy thử ngoài đường và cho Bình một thứ dùng được ngay.

```mermaid
flowchart LR
  P0["Giai đoạn 0<br/>Thử nghiệm: bảy bài thử"] --> G{"Cổng quyết định<br/>Bình chốt nguồn dẫn đường,<br/>màn hình/rung, có dùng HERE"}
  G --> P1["Giai đoạn 1<br/>Dẫn đường xe máy"] --> P2["Giai đoạn 2<br/>Lớp an toàn"] --> P3["Giai đoạn 3<br/>Bản đồ và giao thông"] --> P4["Giai đoạn 4<br/>Hoàn thiện"]
```

Giai đoạn 0 chỉ tạo code bỏ đi. Từ Giai đoạn 1 mới là code sản phẩm, viết theo kế hoạch triển khai riêng của từng giai đoạn.

### Giai đoạn 1: xương sống và dẫn đường xe máy

Kết quả: Bình đi một chuyến xe máy chỉ cần liếc đồng hồ và cảm nhận rung.

- Repo, dựng tự động tệp APK và tệp `.prg`, giao thức phiên bản 1.
- `link` ở cả hai phía, màn dẫn đường, kiểu rung, chính sách màn hình đã chốt.
- Nguồn dẫn đường đã chọn ở cổng quyết định.
- Ghi và phát lại chuyến đi.

Nghiệm thu:

- Chuyến chạy thử 20 phút: không lỡ lượt rẽ nào vì app; Bình phân biệt đúng trái và phải bằng rung.
- Mất kết nối thì đồng hồ báo trong 10 giây và tự nối lại.
- Chuyến đi được ghi lại, và khi phát lại cho ra đúng chuỗi thông điệp đã gửi.

### Giai đoạn 2: lớp an toàn cho xe máy và ô tô

Kết quả: cảnh báo camera, quá tốc độ và đường cấm chạy được cả khi không đặt điểm đến.

- Công cụ dữ liệu: dựng `hanoi.db` từ OpenStreetMap, quy tắc tốc độ mặc định, đợt camera đầu tiên.
- Khớp vị trí vào đoạn đường, xác định giới hạn tốc độ, bộ phát cảnh báo.
- Nút đánh dấu và `user.db`; màn rà soát “cần kiểm tra” trên điện thoại.
- Chế độ ô tô: giọng đọc tiếng Việt và rung đồng hồ, chạy song song với Google Maps.

Nghiệm thu:

- Trên chuyến đi phát lại, mỗi camera đo tốc độ nằm trên đường đang đi được báo trước, đúng chiều đi.
- Cảnh báo quá tốc độ không bật tắt liên tục quanh ngưỡng.
- Trên đường trên cao chạy song song đường bên dưới, app không báo nhầm giới hạn của đường kia; khi không chắc thì không báo.
- Một lần bấm nút tạo điểm đánh dấu lệch không quá 30 m.

### Giai đoạn 3: bản đồ và giao thông

Kết quả: xem được bản đồ quanh mình trên đồng hồ và biết trước kẹt xe.

- Trang bản đồ có vị trí hiện tại và camera gần đó.
- Với nguồn có hình tuyến: vẽ đường tuyến, tô mức kẹt xe theo đoạn, thêm dải kẹt xe trên màn dẫn đường.
- Với nguồn đọc thông báo: báo khi giờ đến trễ thêm quá ngưỡng.

Nghiệm thu: trang bản đồ mở trong 2 giây và không làm chậm màn dẫn đường; cảnh báo trễ giờ khớp với thay đổi giờ đến thực tế.

### Giai đoạn 4: hoàn thiện và vòng đời dữ liệu

Kết quả: app tự duy trì được mà không phải sửa code.

- Lệnh nhập một đợt camera mới và lệnh dựng lại `hanoi.db` hằng tháng.
- Sao lưu và khôi phục `user.db`.
- Đo pin đồng hồ và điện thoại trên chuyến một giờ; tối ưu nếu cần.
- Sổ tay ngắn: cài lại app, cập nhật dữ liệu, xử lý khi Google đổi định dạng thông báo.

Nghiệm thu: Bình tự nhập được một đợt camera mới theo sổ tay mà không cần phiên Claude Code.

## Kiểm thử

Mọi logic được kiểm bằng chuyến đi ghi lại rồi phát lại; chạy xe thật chỉ để nghiệm thu.

- **Ghi và phát lại.** App Android ghi mỗi chuyến ra tệp JSONL: vị trí, thông báo thô, thông điệp gửi và nhận, nút bấm. Bộ phát lại đưa đúng dữ liệu đó vào cùng các giao diện, ở tốc độ thật hoặc nhanh gấp 10. Mỗi chuyến ghi lại thành một ca kiểm thử có đầu vào cố định và chuỗi thông điệp kỳ vọng.
- **Kiểm thử đơn vị trên máy tính.** Bộ đọc thông báo theo các bản ghi thật, khớp đường, giới hạn tốc độ, bộ phát cảnh báo, mã hoá giao thức, bám tuyến.
- **Đồng hồ.** Kiểm thử đơn vị Monkey C cho giải mã giao thức và máy trạng thái; ảnh chụp trình giả lập ở 454×454 cho từng màn hình.
- **Liên kết.** Kiểm thử tự động dùng `Transport` giả. Kiểm thử thật chạy trên thiết bị, vì kết nối giả lập qua ADB [có lỗi làm trình giả lập thoát khi đồng hồ gửi về điện thoại](https://forums.garmin.com/developer/connect-iq/i/bug-reports/connect-iq-simulator-9-1-0-crashes-on-first-communications-transmit-over-tethered-connection).
- **Công cụ dữ liệu.** `pytest` với một mảnh OpenStreetMap nhỏ của Hà Nội và kết quả mẫu; kiểm tra định vị nút giao trên các nút đã biết toạ độ.
- **Chạy thử ngoài đường.** Mỗi giai đoạn có một danh sách kiểm và một mẫu ghi nhận trong `docs/field-tests/`; Bình điền sau chuyến đi.

**Năm tình huống dễ gây lỗi nhất, mỗi tình huống phải có ca kiểm thử**

1. Đường trên cao chạy song song đường bên dưới.
2. Mất tín hiệu GPS trong hầm hoặc giữa nhà cao tầng.
3. Đứt Bluetooth giữa chừng rồi nối lại.
4. Hai lượt rẽ cách nhau dưới 50 m.
5. Thông báo Google Maps đổi định dạng hoặc đổi ngôn ngữ.

## Rủi ro và cách giảm

Ba rủi ro lớn nhất là màn hình AMOLED tự tắt khi đang chạy, sự phụ thuộc vào định dạng thông báo của Google, và điều khoản của các nguồn dẫn đường.

| Rủi ro | Cách giảm |
|---|---|
| Màn AMOLED tắt khi đang chạy và không giữ sáng lâu được | Rung là kênh chính; đánh thức màn quanh mỗi sự kiện; bài thử 3 |
| Google đổi định dạng thông báo, như đã xảy ra với Live Updates | Bộ đọc viết theo bản ghi thật, tự kiểm tra khi khởi động và báo rõ khi không đọc được; đổi nguồn chỉ là thay một lớp |
| Điều khoản: nguồn A nằm trong phạm vi một điều cấm của Google; HERE và Vietmap chưa đọc xong | Cổng quyết định; không dùng nguồn nào trước khi đọc điều khoản hiện hành |
| Tuyến của nguồn thay thế kém Google ở Hà Nội | Bài thử 6 với 10 tuyến quen của Bình trước khi cam kết |
| Liên kết qua Garmin Connect chậm hoặc đứt | Chỉ gửi bản mới nhất, có nhịp giữ kết nối, hiện rõ khi mất kết nối; bài thử 1 |
| Khớp nhầm sang đường song song hoặc đường trên cao | Dùng hướng đi và đoạn đường ngay trước đó; khi không chắc thì không báo tốc độ |
| Dữ liệu camera cũ nhanh vì thành phố lắp thêm liên tục | Nhập theo đợt, tự đánh dấu, hiện ngày dữ liệu trong app |
| Giới hạn tốc độ sai | Hiện độ tin cậy; giá trị mặc định chỉ đổi màu trên màn hình, chỉ rung khi giá trị đã xác nhận hoặc có trong OpenStreetMap |
| Bộ nhớ và hiệu năng trên đồng hồ | Rút gọn đường tuyến, chia khối; bài thử 2 |
| App chép thẳng vào đồng hồ, không qua cửa hàng | Cập nhật bằng cách chép lại tệp `.prg`; quy trình ghi trong sổ tay |
| Phân tâm khi lái | Không yêu cầu thao tác khi xe đang chạy; cảnh báo chỉ là hỗ trợ, biển báo trên đường luôn đúng hơn |

## Chuẩn bị và nguồn tham khảo

Phiên Claude Code cần chạy trên máy tính đã cài Connect IQ SDK và cắm được cáp tới đồng hồ và điện thoại.

**Việc của Bình trước khi bắt đầu**

- Cài Connect IQ SDK Manager, tải SDK mới nhất và tệp thiết bị `fr965`; tạo khoá nhà phát triển.
- Cài Android Studio hoặc bộ công cụ dòng lệnh Android; bật gỡ lỗi USB trên điện thoại, và cho phiên Claude Code biết mẫu máy cùng phiên bản Android.
- Tạo repo GitHub trống, mở phiên Claude Code tại repo đó và đưa tài liệu này vào `docs/`.
- Liệt kê 10 cặp điểm đi–đến hay đi: 5 cho xe máy, 5 cho ô tô.
- Đăng ký tài khoản HERE và tài khoản dùng thử Vietmap; đặt khoá vào biến môi trường trên máy, không dán vào chat hay repo.
- Cài OsmAnd và tải bản đồ Việt Nam.
- Kiểm tra đồng hồ đã có bản đồ Việt Nam.
- Nếu Google Maps trên điện thoại có Live Updates, biết chỗ tắt: Cài đặt Android → Ứng dụng → Maps → Thông báo.

**Môi trường kỹ thuật**

| Phần | Công cụ |
|---|---|
| App Android | Kotlin, Android SDK, Connect IQ Mobile SDK (`com.garmin.connectiq:ciq-companion-app-sdk`) |
| App đồng hồ | Connect IQ SDK, Monkey C, thiết bị `fr965`; chép tệp `.prg` vào đồng hồ qua cáp |
| Dữ liệu | Python, thư viện đọc OpenStreetMap, SQLite |
| Theo dõi công việc | GitHub issues, `gh` |

**Nguồn đã dùng**

- Garmin: [bảng thiết bị tương thích](https://developer.garmin.com/connect-iq/compatible-devices/), [WatchUi.MapView](https://developer.garmin.com/connect-iq/api-docs/Toybox/WatchUi/MapView.html), [Toybox.Attention](https://developer.garmin.com/connect-iq/api-docs/Toybox/Attention.html), [báo lỗi trình giả lập khi gửi qua ADB](https://forums.garmin.com/developer/connect-iq/i/bug-reports/connect-iq-simulator-9-1-0-crashes-on-first-communications-transmit-over-tethered-connection), [Android Authority về app Google Maps trên Garmin](https://www.androidauthority.com/garmin-google-maps-app-3575661/).
- Google: [chính sách Routes API](https://developers.google.com/maps/documentation/routes/policies), [điều khoản Google Maps Platform](https://cloud.google.com/maps-platform/terms), [điều khoản bổ sung của Google Maps cho người dùng](https://www.google.com/intl/vi/help/terms_maps/).
- Đọc thông báo Google Maps: [Gadgetbridge, mục dẫn đường](https://gadgetbridge.org/basics/integrations/navigation/), [GMapsParser](https://github.com/3v1n0/GMapsParser) (giấy phép LGPL-3.0).
- HERE: [scooter routing](https://docs.here.com/routing/docs/scooter-routing), [spans](https://docs.here.com/routing/docs/span), [các gói và hạn mức](https://developers.here.com/plans), [điều khoản nền tảng bản 2020](https://legal.here.com/terms/here-platform/terms-2020).
- Vietmap: [Route API v4](https://maps.vietmap.vn/docs/map-api/route-version/route-v4/), [tổng quan và dùng thử](https://maps.vietmap.vn/docs/map-api/overview/).
- Hà Nội: [Tuổi Trẻ về vị trí 1.837 camera AI](https://tuoitre.vn/ha-noi-cong-bo-vi-tri-lap-1-837-camera-ai-phat-nguoi-sap-lap-them-2-460-chiec-20260401230524265.htm), [VietNamNet về các dự án camera AI năm 2026](https://vietnamnet.vn/ha-noi-du-kien-lap-hon-20-000-camera-ai-tren-993-tuyen-pho-noi-do-2535456.html), [Thư Viện Pháp Luật về tốc độ tối đa theo Thông tư 38/2024/TT-BGTVT](https://thuvienphapluat.vn/phap-luat/toc-do-toi-da-cho-phep-trong-khu-vuc-dong-dan-cu-toc-do-toi-da-ngoai-khu-dan-cu-bien-bao-khu-dan-cu-729542-203093.html).

**Nên đọc khi triển khai**

Người soạn chưa đọc ba tài liệu này; phiên Claude Code đọc trước khi dùng.

- [Mẫu Comm của Garmin cho Mobile SDK Android](https://github.com/garmin/connectiq-android-sdk).
- [Tài liệu tham chiếu HERE Routing API v8](https://docs.here.com/routing/reference).
- Nguyên văn Thông tư 38/2024/TT-BGTVT và điều khoản hiện hành của HERE, Vietmap, OsmAnd.

---

_Nguồn: Claude Doc “Kế hoạch xây dựng app dẫn đường cho Garmin Forerunner 965” (https://claude.ai/artifact/CE3oyDAtBCY6YGPKvo5bE8), bản rev 17, chép ngày 2026-12-20. Bản Doc là bản gốc; tệp này là bản chép để phiên Claude Code đọc trong repo._
