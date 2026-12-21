# Danh sách camera

Mỗi đợt công bố của Công an TP Hà Nội là một tệp CSV, đặt tên theo ngày công bố: `YYYY-MM-DD.csv`.
Danh sách gốc là ảnh đăng trên báo; bước chép ảnh thành CSV giao cho Gemini rồi rà tay
(xem `docs/roles.md`). Không dùng bộ định vị địa chỉ thương mại để lấy toạ độ.

## Cột

| Cột | Bắt buộc | Nội dung |
|---|---|---|
| `site_id` | có | Số thứ tự trong danh sách gốc |
| `district` | không | Quận/huyện nếu nguồn có nêu |
| `location` | có | Mô tả vị trí nguyên văn trong nguồn |
| `street_a` | có | Tên đường thứ nhất, viết như trên biển (có dấu) |
| `street_b` | không | Tên đường thứ hai nếu là nút giao; để trống nếu camera phủ cả tuyến phố |
| `camera_type` | không | Loại camera nếu nguồn có nêu (xử lý vi phạm, đo tốc độ, đếm lưu lượng…) |
| `camera_count` | không | Số camera tại điểm nếu nguồn có nêu |
| `source` | có | Tên nguồn và link bài báo |
| `source_date` | có | Ngày công bố, `YYYY-MM-DD` |
| `kind` | không | `point` (mặc định) hoặc `line` (camera theo cả tuyến `street_a`) |
| `transcription_note` | không | Ghi chú khi chép từ ảnh: sửa chính tả tên đường, mốc, chữ đọc chưa chắc |

## Định vị

```bash
pip install -e tools
python -m gnavtools.cameras data/cameras/2026-04-01.csv --osm hanoi.osm.pbf --out located.csv
```

Cột `match` trong kết quả:

- `exact`: hai đường có đúng một nút chung.
- `clustered`: nhiều nút chung trong bán kính 150 m (thường là đường đôi); lấy tâm.
- `ambiguous`: hai đường giao nhau ở nhiều chỗ xa nhau; cần rà tay.
- `not_found`: có cả hai tên nhưng không có nút chung; cần rà tay.
- `street_not_found`: không thấy tên đường trong OSM; sửa tên hoặc rà tay.
- `manual`: điểm chỉ có một tên (mốc như "trụ sở Liên Hợp Quốc", nút mang tên riêng như "Ngã tư Sở"); rà tay.
- `line`: camera theo cả tuyến phố (`kind=line`).

Workflow `data` tự định vị mọi tệp trong thư mục này và đưa danh sách cần rà tay vào artifact `hanoi-osm-coverage`.

`hanoi.osm.pbf` lấy từ artifact `hanoi-osm-coverage` của workflow `data`.
