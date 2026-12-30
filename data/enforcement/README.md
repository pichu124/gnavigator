# Chỗ đang phạt nguội, rút từ thông báo của công an

Công an các tỉnh công bố danh sách xe vi phạm, có ghi chỗ vi phạm và lỗi. Tệp ở đây **chỉ chép địa điểm và loại lỗi**,
không chép biển số, thời gian hay bất cứ thông tin nào về người và xe.

- Một dòng là một chỗ đã có xe bị phạt trong kỳ công bố, không phải bằng chứng có camera cố định. Lỗi tốc độ có thể do máy bắn
  tốc độ lưu động ghi. Vì vậy app phải gọi là "chỗ hay phạt", không gọi là "camera".
- `km` trống nghĩa là nguồn chỉ ghi tên đường và xã, khi đó chỉ biết đoạn đường, không biết điểm.
- `confidence` 2: chép từ thông báo chính thức đăng lại trên báo.
- `lat`, `lon` chỉ có ở chỗ tính được từ số km: đo dọc đường trên OSM từ một mốc km đã công bố, rồi kiểm tra điểm tính ra nằm đúng
  xã mà công an ghi. Cách tính từng dòng ở `note`. Sai số có thể vài trăm mét. Tháng 12/2026 được 11 trong 14 chỗ có số km.
- Dòng lỗi tốc độ có toạ độ được đưa vào app thành "chỗ hay phạt tốc độ" (`roadsdb --spots`), trừ khi trong 300 m đã có camera đo tốc độ.
- Đọc tay vài bài mỗi kỳ; không tải tự động từ trang báo.
