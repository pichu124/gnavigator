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

## Hạn chế

- **Quy tắc tốc độ mặc định chưa đối chiếu nguyên văn** Thông tư 38/2024/TT-BGTVT (`VERIFIED_AGAINST_TEXT = False`). Ngày 2026-12-21: thuvienphapluat.vn chặn truy cập tự động bằng Cloudflare; các cổng vbpl.vn, vanban.chinhphu.vn, mt.gov.vn không vào được từ phiên cloud; Gemini không chạy được trong phiên này. Cần Bình gửi nguyên văn Điều 6–8 (dán chữ hoặc tệp PDF), hoặc giao Gemini trên máy của Bình.
- Khung bao chưa phải ranh giới hành chính.
- Chưa phân biệt maxspeed riêng cho xe máy (`maxspeed:motorcycle`).

## Còn lại

- [ ] Nhập thử một đợt camera. Cần ảnh danh sách đợt 1; Gemini chép thành CSV theo `data/cameras/README.md`; chạy `python -m gnavtools.cameras` rồi rà các dòng không khớp.
- [ ] Đối chiếu nguyên văn Thông tư 38.
- [ ] Bình kiểm chứng giới hạn tốc độ của khoảng 20 đoạn ngoài thực tế.
- [ ] So 200 đoạn ngẫu nhiên với HERE, nếu điều khoản cho phép.
