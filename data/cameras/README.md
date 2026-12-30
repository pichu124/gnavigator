# Danh sách camera

Mỗi đợt công bố của Công an TP Hà Nội là một tệp CSV, đặt tên theo ngày công bố: `YYYY-MM-DD.csv`.
Tỉnh, thành khác nằm trong thư mục riêng (`hai-phong/`), vì tên phố hay trùng nhau: mỗi nơi được định vị
trong khung bản đồ của nơi đó (`.github/scripts/build-roads.sh`).
Danh sách dự kiến (chưa xác nhận đã lắp) thêm hậu tố: `YYYY-MM-DD-du-kien-<tháng dự kiến>.csv`.

| Tệp | Số điểm | Trạng thái |
|---|---:|---|
| `2026-04-01.csv` | 195 | 1.837 camera AI đang vận hành (ảnh 1–6 trong bài) |
| `2026-04-01-du-kien-2026-07.csv` | 276 | 2.460 camera dự kiến vận hành tháng 7/2026 (ảnh 1-1 đến 8 trong bài) |
| `hai-phong/2025-03-31.csv` | 33 | 30 nút phạt nguội và 3 chỗ đo tốc độ, vận hành từ 31/3/2025 |
| `vn-road-data/2026-12-27.csv` | 611 | các tỉnh miền Bắc, chuyển từ bộ dữ liệu mở vn-road-data; chỉ bù chỗ hai nguồn trên chưa có |

Tin báo chí ngày 1/7/2026 nói đợt 2 đã vận hành tại 238 nút giao, ít hơn 276 điểm dự kiến; đến 21/12/2026
chưa thấy danh sách vị trí chính thức sau khi lắp. Khi có danh sách đó, thêm tệp mới và bỏ tệp dự kiến.
Danh sách gốc là ảnh đăng trên báo; bước chép ảnh thành CSV giao cho Gemini rồi rà tay
(xem `docs/roles.md`). Không dùng bộ định vị địa chỉ thương mại để lấy toạ độ.

## vn-road-data

[vn-road-data](https://github.com/vungoduyhd/vn-road-data) (giấy phép ODbL 1.0) gom danh sách camera do công an các tỉnh công bố,
đã có toạ độ. Tệp ở đây là phần miền Bắc của bản 72f11ab (27/12/2026), chuyển sang cột của ta bằng `gnavtools.vnroad`
(lệnh đầy đủ nằm ở đầu tệp đó) và cũng theo giấy phép ODbL 1.0. Mỗi dòng giữ công an tỉnh nào công bố, ngày và link gốc ở `source`.

- Đối chiếu với tệp Hà Nội của ta: 281 trong 286 điểm chung cách nhau dưới 40 m. Bốn điểm dự kiến của ta đặt sai 140–270 m, đã sửa theo họ.
- Danh sách dự kiến của Hà Nội (`hanoi-2`) mang `planned`; danh sách công bố trước năm 2023 mang `unsure`.
- Bỏ `hanoi-1/67` vì hai bên hiểu tên nút khác nhau (Trần Phú gặp Sơn Tây hay Lê Trực) và chưa rõ bên nào đúng.
- Khi dựng dữ liệu, điểm của họ chỉ được thêm nếu trong 60 m chưa có điểm nào, hoặc ta mới có điểm chưa chắc mà họ biết chắc.

## Camera trong OpenStreetMap

Không có tệp ở đây: `gnavtools.roadsdb` đọc thẳng từ bản đồ (`highway=speed_camera`, camera có `surveillance` hoặc `surveillance:zone` là `traffic`, ALPR),
chỉ thêm chỗ chưa có điểm nào trong 60 m và luôn mang cờ chưa chắc. Ngày 30/12/2026 có 17 chỗ như vậy.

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
| `status` | không | `operating` (mặc định, đã vận hành), `planned` (dự kiến) hoặc `unsure` (đã vận hành nhưng vị trí chỉ ước được) |
| `lat`, `lon` | không | Toạ độ đọc tay trên bản đồ OSM khi tên đường không đủ để tìm; lý do ghi ở `transcription_note` |
| `heading` | không | Chiều đi bị ghi hình, độ, 0 = bắc; để trống nếu nguồn không nói (coi như cả hai chiều) |

Báo chí nói đợt 2 có 30 camera đo tốc độ nhưng danh sách không ghi điểm nào. 30 điểm cuối (247–276) đều nằm trên đại lộ
Thăng Long, cầu lớn và đường ra sân bay, nên được suy ra là nhóm này. 16 điểm đã có vị trí mang loại `đo tốc độ` (15 điểm tính
theo số km và mốc trên OSM, cách tính và sai số ghi ở `transcription_note`); 14 điểm còn lại chưa định vị được.

Điểm `planned` và `unsure` được đánh dấu "chưa chắc" trong app: vẽ rỗng, nét đứt, dấu hỏi. Chúng rung theo cùng quy tắc
với điểm chắc chắn, vì đợt 2 đã vận hành từ 1/7/2026: camera đo tốc độ rung khi sắp tới, camera khác chỉ rung khi đang vượt tốc độ.
Điểm chưa chắc cách một điểm khác dưới 60 m thì bỏ, vì nút đó đã có dấu.

## Định vị

```bash
pip install -e tools
python -m gnavtools.cameras data/cameras/2026-04-01.csv --osm hanoi.osm.pbf --out located.csv
```

Cột `match` trong kết quả:

- `fixed`: toạ độ đọc tay có sẵn trong tệp.
- `exact`: hai đường có đúng một nút chung.
- `near`: hai đường không chung nút nhưng đi sát nhau dưới 40 m (nút có đảo giao thông, nhánh rẽ); lấy chỗ sát nhất. Nên xem lại.
- `landmark`: theo mốc có tên trong OSM (trường học, bến xe, trụ sở…), lấy điểm trên `street_a` gần mốc nhất (trong 300 m). Nên xem lại.
- `by_neighbors`: hai đường giao nhau ở nhiều chỗ; chọn chỗ gần các điểm có STT lân cận (danh sách xếp theo khu vực). Nên xem lại.
- `clustered`: nhiều nút chung trong bán kính 150 m (thường là đường đôi); lấy tâm.
- `ambiguous`: hai đường giao nhau ở nhiều chỗ xa nhau; cần rà tay.
- `not_found`: có cả hai tên nhưng không có nút chung; cần rà tay.
- `street_not_found`: không thấy tên đường trong OSM; sửa tên hoặc rà tay.
- `manual`: điểm chỉ có một tên (mốc như "trụ sở Liên Hợp Quốc", nút mang tên riêng như "Ngã tư Sở"); rà tay.
- `line`: camera theo cả tuyến phố (`kind=line`).

Khi tên đường không đủ, công cụ dùng thêm số hiệu trên bản đồ (QL32, ĐT.419).

Workflow `data` tự định vị mọi tệp trong thư mục này và đưa danh sách cần rà tay vào artifact `hanoi-osm-coverage`.

`hanoi.osm.pbf` lấy từ artifact `hanoi-osm-coverage` của workflow `data`.
