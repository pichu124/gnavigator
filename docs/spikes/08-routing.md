# Tính tuyến trên điện thoại (23/12, app 0.3.0)

App tự tính tuyến từ dữ liệu OSM có sẵn trong máy, không cần mạng và không cần Google Maps đang dẫn đường. Chế độ đọc
thông báo Google Maps vẫn giữ: khi không chạy tuyến tự tính thì app dùng chỉ dẫn của Google như trước.

## Cách làm

- `RoadGraph`: hai đường nối nhau khi dùng chung một nút OSM, nên cầu vượt không bị nối với đường bên dưới.
- `Router`: A* theo trạng thái "tới điểm nào, theo chiều nào", để tính phí rẽ và cấm rẽ. Tôn trọng một chiều, đường cấm
  xe máy/ô tô, và cấm rẽ tại một nút. Tránh đi xuyên đường nội bộ, và tới đúng phía đường của điểm đến.
- `RouteBuilder`: gộp các nút của một giao lộ rộng thành một lần rẽ, nhận ra quay đầu qua dải phân cách, đếm lối ra vòng xuyến.
- `Router.others`, `RouteChoices`: thêm tối đa hai tuyến để chọn. Tuyến có cao tốc thì thử trước một tuyến không đi cao tốc.
  Tính lại giữa đường thì giữ đúng kiểu tuyến đã chọn (`Route.sameAgain`).
- Chỗ gần nơi đến (hoặc nơi đi) là đường nội bộ không nối ra ngoài thì dời sang đường gần nhất vào được (`Router.reach`).
- `NavSession`: chỉ dẫn, rung trước chỗ rẽ, tính lại khi lệch tuyến, kết thúc sau khi tới nơi 15 giây.

## Kết quả

| Kiểm tra | Kết quả |
|---|---|
| 60 cặp điểm ngẫu nhiên × 2 loại xe, dữ liệu Hà Nội thật | 120/120 có tuyến; không đoạn nào ngược chiều, vào đường cấm hay rẽ chỗ cấm |
| Chạy giả dọc các tuyến đó | tới nơi cả 120, không lần nào đòi tính lại nhầm |
| So với 2 chuyến đi thật | trùng 100% và 99% đường đã đi |
| Thời gian ước tính ban đầu | chỉ bằng nửa thời gian thật của chuyến 3,8 km giờ cao điểm; đã nhân hệ số 1,6 (phố) và 1,2 (đường lớn) |

## Sửa ngày 31/12: cảnh báo theo tuyến, chọn tuyến

Trước đây phần cảnh báo tự đoán đường phía trước, không biết xe sắp rẽ. Nay `SafetyEngine.planned` nhận tuyến từ
`Navigator`, hoặc khúc đường qua góc rẽ sắp tới (300 m) khi Google Maps dẫn.

Chạy giả 40 cặp điểm ngẫu nhiên ở Hà Nội cho mỗi loại xe, khoảng 850 km, GPS lệch cỡ 5 m (xe máy / ô tô):

| Đo | Trước | App tự dẫn | Google Maps dẫn |
|---|---|---|---|
| Đang hiện camera không nằm trên tuyến (phần thời gian) | 3,7% / 4,4% | 1,1% / 0,9% | 2,9% / 3,5% |
| Camera trên tuyến trong 500 m mà không hiện | 3,0% / 2,7% | 0,6% / 0,7% | 2,2% / 1,8% |
| Camera báo khi còn dưới 250 m | 3,1% / 1,2% | 0 / 0 | 1,5% / 0,3% |
| Nhận nhầm sang đường khác | 2,8% / 3,8% | 0,3% / 0,2% | 2,7% / 3,8% |

- Hai chỗ rẽ cách nhau dưới 80 m chiếm 9,0% / 7,5% số chỉ dẫn; nay báo chung một lần.
- 60 chuyến ngẫu nhiên mỗi loại xe: 57 / 58 chuyến có thêm tuyến để chọn. Bắt đầu lại từ giữa tuyến đã chọn thì 199/200 lần vẫn ra đúng tuyến đó.
- 500 địa điểm quanh Hà Nội mỗi loại xe: trước đây khoảng 0,5% báo "không tìm được tuyến", nay không còn.
- Đèn giao thông (`highway=traffic_signals` của OSM, khoảng 1.000 ngã tư trên các đường có trong app) hiện trên bản đồ khi nhìn
  gần và được đếm cho từng tuyến. Chỉ đếm đèn nằm đúng trên đường đi. OSM còn thiếu đèn, và thời gian ước tính chưa dùng tới số đèn.
- Đã thử rồi bỏ vì không giúp gì trên số đo: tự chỉnh giờ đến theo tốc độ đang chạy (sai trung bình vẫn 3 phút trên chuyến thật
  14 phút), và bắt đầu tính lại từ con đường app đang nhận ra.
- Biển tốc độ trên ô tô khác với đường đang đi 9% thời gian: phần lớn là chủ ý, khi hai đường chồng nhau thì hiện mức thấp.

## Chưa biết hoặc còn thiếu

- Không biết kẹt xe. Hệ số thời gian mới dựa trên một chuyến.
- Hà Nội mới có 687 chỗ cấm rẽ trong dữ liệu; biển cấm rẽ ngoài đường có thể nhiều hơn. Cấm rẽ theo giờ và cấm rẽ qua
  nhiều đoạn chưa được tính.
- Các số ở mục 31/12 là chạy giả trên bản đồ; chưa có chuyến thật nào với bản này.
- Đường tuyến trên đồng hồ mới qua kiểm tra cú pháp, chưa chạy trên trình giả lập hay đồng hồ thật.
- Link rút gọn của Google Maps chưa thử với link thật (máy dựng không vào được tên miền đó).
