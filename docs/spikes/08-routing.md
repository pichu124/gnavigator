# Tính tuyến trên điện thoại (23/12, app 0.3.0)

App tự tính tuyến từ dữ liệu OSM có sẵn trong máy, không cần mạng và không cần Google Maps đang dẫn đường. Chế độ đọc
thông báo Google Maps vẫn giữ: khi không chạy tuyến tự tính thì app dùng chỉ dẫn của Google như trước.

## Cách làm

- `RoadGraph`: hai đường nối nhau khi dùng chung một nút OSM, nên cầu vượt không bị nối với đường bên dưới.
- `Router`: A* theo trạng thái "tới điểm nào, theo chiều nào", để tính phí rẽ và cấm rẽ. Tôn trọng một chiều, đường cấm
  xe máy/ô tô, và cấm rẽ tại một nút. Tránh đi xuyên đường nội bộ, và tới đúng phía đường của điểm đến.
- `RouteBuilder`: gộp các nút của một giao lộ rộng thành một lần rẽ, nhận ra quay đầu qua dải phân cách, đếm lối ra vòng xuyến.
- `NavSession`: chỉ dẫn, rung trước chỗ rẽ, tính lại khi lệch tuyến, kết thúc sau khi tới nơi 15 giây.

## Kết quả

| Kiểm tra | Kết quả |
|---|---|
| 60 cặp điểm ngẫu nhiên × 2 loại xe, dữ liệu Hà Nội thật | 120/120 có tuyến; không đoạn nào ngược chiều, vào đường cấm hay rẽ chỗ cấm |
| Chạy giả dọc các tuyến đó | tới nơi cả 120, không lần nào đòi tính lại nhầm |
| So với 2 chuyến đi thật | trùng 100% và 99% đường đã đi |
| Thời gian ước tính ban đầu | chỉ bằng nửa thời gian thật của chuyến 3,8 km giờ cao điểm; đã nhân hệ số 1,6 (phố) và 1,2 (đường lớn) |

## Chưa biết hoặc còn thiếu

- Không biết kẹt xe. Hệ số thời gian mới dựa trên một chuyến.
- Hà Nội mới có 687 chỗ cấm rẽ trong dữ liệu; biển cấm rẽ ngoài đường có thể nhiều hơn. Cấm rẽ theo giờ và cấm rẽ qua
  nhiều đoạn chưa được tính.
- Đường tuyến trên đồng hồ mới qua kiểm tra cú pháp, chưa chạy trên trình giả lập hay đồng hồ thật.
- Link rút gọn của Google Maps chưa thử với link thật (máy dựng không vào được tên miền đó).
