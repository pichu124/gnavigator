# Chỗ đang phạt nguội, rút từ thông báo của công an

Công an các tỉnh công bố danh sách xe vi phạm, có ghi chỗ vi phạm và lỗi. Tệp ở đây **chỉ chép địa điểm và loại lỗi**,
không chép biển số, thời gian hay bất cứ thông tin nào về người và xe.

- Một dòng là một chỗ đã có xe bị phạt trong kỳ công bố, không phải bằng chứng có camera cố định. Lỗi tốc độ có thể do máy bắn
  tốc độ lưu động ghi. Vì vậy app phải gọi là "chỗ hay phạt", không gọi là "camera".
- `km` trống nghĩa là nguồn chỉ ghi tên đường và xã, khi đó chỉ biết đoạn đường, không biết điểm.
- `confidence` 2: chép từ thông báo chính thức đăng lại trên báo. Chưa có dòng nào được định vị toạ độ hay đưa vào app.
- Đọc tay vài bài mỗi kỳ; không tải tự động từ trang báo.
