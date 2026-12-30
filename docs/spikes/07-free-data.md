# Bài thử 7: dữ liệu miễn phí phủ đến đâu?

Trạng thái: **đang làm**. Đã có phần OpenStreetMap; còn nhập thử danh sách camera, kiểm chứng ngoài đường và so với HERE. Issue: #9.

## Cách đo

- Workflow `data` (`.github/workflows/data.yml`) tải bản trích Geofabrik Việt Nam, cắt theo khung bao Hà Nội bằng `osmium extract`, rồi chạy `python -m gnavtools.coverage`.
- Mốc dữ liệu OSM: 2026-12-19T21:20:56Z.
- Hai vùng, đều là **khung chữ nhật gần đúng**, chưa phải ranh giới hành chính:
  - Nội đô: 105.74, 20.95 – 105.92, 21.10
  - Hà Nội: 105.28, 20.56 – 106.03, 21.39. Khung này lấn sang một phần tỉnh lân cận.
- Một đoạn được tính vào vùng nếu điểm giữa của nó nằm trong khung. Độ dài tính theo km.
- “maxspeed (số)”: đoạn có `maxspeed`, `maxspeed:forward` hoặc `maxspeed:backward` mang giá trị số.
- “Khác mặc định”: tỉ lệ km có maxspeed số khác với mặc định cho ô tô con trong khu đông dân cư (60 hoặc 50 km/h), theo `gnavtools.speed_rules`.

## Kết quả: giới hạn tốc độ

| Vùng | Cấp đường | km | có maxspeed số | trong đó khác mặc định |
|---|---|---:|---:|---:|
| Nội đô | đường chính (trunk → tertiary) | 1.420 | **61%** | 16% |
| Nội đô | trunk | 140 | 76% | 40% |
| Nội đô | primary | 430 | 58% | 9% |
| Nội đô | secondary | 270 | 65% | 18% |
| Nội đô | tertiary | 487 | 53% | 17% |
| Nội đô | residential | 1.999 | 14% | 17% |
| Nội đô | motorway (gồm đường trên cao) | 94 | 83% | — |
| Hà Nội | đường chính | 9.204 | **28%** | 23% |

Thẻ phụ trên đường chính nội đô:

| Thẻ | Tỉ lệ km |
|---|---:|
| `name` | 90% |
| `oneway` | 63% |
| `lanes` | 82% |
| `motorcycle` / `moped` / `motor_vehicle` / `motorcar` | 12% |

Cách xếp đường chính nội đô vào hai nhóm tốc độ của Thông tư 38:

| Nhóm, căn cứ | km |
|---|---:|
| Đường đôi, theo thẻ | 662 |
| Đường đôi, đoán theo cấp đường | 38 |
| Đường thường, theo thẻ | 575 |
| Đường thường, đoán | 50 |

Phần đoán theo cấp đường chỉ chiếm khoảng 6%.

## Kết quả: camera trong OSM

| Vùng | `highway=speed_camera` | `man_made=surveillance` (giao thông) |
|---|---:|---:|
| Nội đô | 1 | 7 |
| Hà Nội | 8 | 8 |

OSM gần như không có camera ở Hà Nội. Nguồn camera thực tế phải là danh sách công bố của Công an Hà Nội và điểm Bình tự đánh dấu, đúng như spec.

## Nhận định sơ bộ

- **Nội đô dùng được OSM làm nguồn giới hạn tốc độ thứ hai.** 61% km đường chính đã có maxspeed; phần còn lại dùng mặc định theo loại đường. Thẻ `lanes` và `oneway` đủ dày để xếp đường đôi hay đường thường gần như hoàn toàn theo thẻ.
- **16% km có maxspeed khác mặc định.** Nhiều khả năng là các trục có biển riêng, như trunk ở 80 km/h trên đường trên cao. Đây là ứng viên cho `data/speed_overrides.csv`, nhưng chỉ đưa vào sau khi Bình xác nhận ngoài đường.
- **Ngoài nội đô độ phủ thấp (28%),** nhưng phạm vi hiện tại là nội thành.
- Chưa đủ dữ liệu để kết luận có cần HERE hay không. Còn thiếu hai thứ:
  - Bình kiểm chứng khoảng 20 đoạn, để biết maxspeed của OSM và giá trị mặc định đúng tới đâu.
  - So 200 đoạn với HERE, nếu điều khoản cho phép (bài thử 6).

## Khớp đường trên điện thoại (23/12, app 0.2.1)

`RealRoadsTest` lái giả 3.000 chuyến mỗi nhóm trên roads.bin (285.225 đường, 168 camera), GPS lệch 6 m cả chuyến và
rung 3 m mỗi điểm. Đây là mô phỏng: chỉ đo việc khớp đúng đoạn đường, **không** đo việc giá trị OSM có đúng biển ngoài đường.

| Nhóm | đúng | không rõ | hiện thấp hơn | hiện cao hơn | báo vượt nhầm |
|---|---:|---:|---:|---:|---:|
| Xe máy, mọi đường | 2.797 | 134 | 64 | 5 | 3 |
| Ô tô, mọi đường | 2.716 | 178 | 99 | 7 | 5 |
| Xe máy, có đường song song khác giới hạn trong 25 m | 2.034 | 89 | 840 | 37 | 48 |
| Ô tô, có đường song song khác giới hạn trong 25 m | 1.906 | 182 | 850 | 62 | 51 |

- Khi chưa chắc đang ở đường nào: biển xám hiện mức thấp, chỉ rung khi vượt mức cao.
- `maxspeed` chung trên 70 không dùng cho xe máy (thường là mức của ô tô) nếu không có `maxspeed:motorcycle`.
- Ngoài khung nội đô không có `maxspeed` thì để không rõ, vì chưa biết đoạn nào là khu đông dân cư.

## Các nguồn khác đã xét (30/12)

Đây là cách hiểu kỹ thuật, không phải tư vấn pháp lý.

| Nguồn | Kết quả | Dùng được không |
|---|---|---|
| Overture Maps (bản 2026-12-16.0) | Khung nội đô: 57% của 1.484 km đường chính có giới hạn tốc độ; khung Hà Nội: 24% của 9.188 km. Không cao hơn OSM ở bảng trên. Phần đường lấy từ TomTom chỉ khoảng 79 km và không thấy ghi TomTom là nguồn giới hạn tốc độ | Không cần: không thêm được gì |
| Mapillary (biển báo nhận từ ảnh) | [Điều khoản](https://www.mapillary.com/terms) cấm dùng dịch vụ với hệ thống dẫn đường theo thời gian thực. Mục 13 cho phép dùng để đóng góp cho OSM | Không dùng trực tiếp trong app |
| Vietmap | [Trang tổng quan](https://maps.vietmap.vn/docs/map-api/overview/) nói có hơn 200.000 biển báo, giới hạn tốc độ và vị trí camera. Các trang tài liệu đã đọc (Route v4, map matching, SDK Android) không có trường nào trả về các giá trị này. Chưa đọc được điều khoản sử dụng | Phải hỏi Vietmap |
| AI Maps (aimaps.vn) | Trang giới thiệu bên thứ ba ([mwm.ai](https://mwm.ai/apps/ai-maps/6799399486), đoạn trích tìm kiếm) ghi khoảng 440.000 điểm giới hạn tốc độ, 25.700 camera, 25.300 biển báo. Không tìm thấy API công khai; chưa đọc được điều khoản | Phải hỏi AI Maps |
| Waze | [Điều khoản](https://support.google.com/waze/answer/12373727) cấm sao chép và lấy dữ liệu tự động (đoạn trích tìm kiếm) | Không |

Phần thiếu ở nội đô tập trung: trong 640 km đường chính chưa có giới hạn tốc độ (518 km có tên đường), 58 tên đường
chiếm một nửa phần có tên, 141 tên chiếm ba phần tư. Đánh dấu ngoài đường theo danh sách này là cách bù hiệu quả nhất.

## Cách tự có dữ liệu biển báo và camera (30/12)

| Cách | Đã thử được gì | Hạn chế |
|---|---|---|
| Danh sách xe bị phạt do công an công bố | Hai thông báo tháng 12/2026 cho 41 chỗ (29 chỗ phạt tốc độ, 14 chỗ có số km), chép ở `data/enforcement/` | Mới có Bắc Ninh, Ninh Bình; có nơi chỉ ghi tên đường và xã; có thể là máy bắn lưu động |
| Ảnh Mapillary, sửa vào OSM bằng tay | Điều khoản mục 13 cho phép dùng để biên tập OSM; trình sửa iD có sẵn lớp biển báo | Phải nhìn và nhập từng biển; chưa đo được độ phủ ảnh ở Hà Nội; không lấy thẳng vào app |
| Máy tự đọc biển từ video khi lái | Có sẵn [mô hình 82 loại biển Việt Nam](https://huggingface.co/star092304/traffic-sign-detection-vietnam-yolo), đủ các mức 10–120 km/h và biển khu dân cư; [bộ ảnh 10.157 tấm](https://huggingface.co/datasets/star092304/Traffic-sign-detection-VietNam) | Độ đúng khoảng 96% do tác giả tự công bố, chưa thử trên đường thật; giấy phép của mô hình và bộ ảnh ghi chưa nhất quán, phải làm rõ trước khi đưa vào app |
| Ghép nhiều lượt đi qua cùng một biển | [Pedersen và Torp 2021](https://vbn.aau.dk/ws/files/466935214/3469830.3470900.pdf) đạt sai số trung bình khoảng 5 m với hai lượt (đoạn trích tìm kiếm) | Chưa đọc toàn văn |
| Dữ liệu mở của nhà nước | Không tìm thấy bộ toạ độ biển báo nào | Một lượt tìm, chưa loại trừ hẳn |

## Hạn chế

- Quy tắc tốc độ mặc định đã đối chiếu nguyên văn Điều 6–8 Thông tư 38/2024/TT-BGTVT ngày 2026-12-21; cả sáu giá trị khớp. Bản trích: `data/legal/tt38-2024-dieu6-8.md`. Chưa có định nghĩa “đường đôi”, “khu vực đông dân cư”.
- Khung bao chưa phải ranh giới hành chính.
- Chưa phân biệt maxspeed riêng cho xe máy (`maxspeed:motorcycle`).

## Còn lại

- [ ] Nhập thử một đợt camera. Cần ảnh danh sách đợt 1; Gemini chép thành CSV theo `data/cameras/README.md`; chạy `python -m gnavtools.cameras` rồi rà các dòng không khớp.
- [x] Đối chiếu nguyên văn Thông tư 38 (Điều 6–8).
- [ ] Bình kiểm chứng giới hạn tốc độ của khoảng 20 đoạn ngoài thực tế.
- [ ] So 200 đoạn ngẫu nhiên với HERE, nếu điều khoản cho phép.

## Kiểm tra biển tốc độ ngoài thực địa (việc của Bình)

`python -m gnavtools.fieldcheck` chọn 20 tuyến trong khung nội đô (workflow `data`, bước *Pick field-check roads*).
Tệp `fieldcheck.csv` trong artifact `hanoi-osm-coverage` có toạ độ, link bản đồ và các cột trống để điền.

| # | Nhóm | Tuyến | OSM ghi (km/h) | Mặc định TT38 cho xe mô tô (km/h) |
|---:|---|---|---|---:|
| 1 | OSM khác mặc định | Đại lộ Thăng Long | 50/60/100 | 60 |
| 2 | OSM khác mặc định | Đỗ Mười | 50 | 60 |
| 3 | OSM khác mặc định | Vành đai 2 | 60/80 | 60 |
| 4 | OSM khác mặc định | Trường Sa | 60/80/90 | 60 |
| 5 | OSM khác mặc định | Phạm Tu | 50/60 | 60 |
| 6 | OSM khác mặc định | Quang Trung | 50/60 | 60 |
| 7 | OSM khác mặc định | Cầu Vĩnh Tuy | 40/60 | 60 |
| 8 | OSM khác mặc định | Cầu Nhật Tân (làn xe máy) | 60 | 50 |
| 9 | OSM khớp | Võ Chí Công | 60 | 60 |
| 10 | OSM khớp | Nguyễn Văn Linh | 60 | 60 |
| 11 | OSM khớp | Cầu Diễn | 60 | 60 |
| 12 | OSM khớp | Ngọc Hồi | 60 | 60 |
| 13 | OSM khớp | Hồ Tùng Mậu | 60 | 60 |
| 14 | OSM khớp | Quốc lộ 3 | 50 | 50 |
| 15 | OSM thiếu | Cầu Nhật Tân | - | 60 |
| 16 | OSM thiếu | Giáp Hải | - | 60 |
| 17 | OSM thiếu | Đường trục phía Nam | - | 60 |
| 18 | OSM thiếu | ĐT.379 | - | 60 |
| 19 | OSM thiếu | Cầu vượt nút giao Cầu Giấy | - | 60 |
| 20 | OSM thiếu | Ba La | - | 50 |

Khi đi qua mỗi tuyến, ghi: con số trên biển (nếu có), biển có riêng cho ô tô/xe máy không, vị trí biển
(đầu tuyến, sau nút nào), ngày. Không có biển thì ghi "không thấy biển". Tuyến nào không tiện đi thì bỏ qua
hoặc thay bằng tuyến hay đi; mục tiêu là khoảng 20 điểm đã kiểm.
