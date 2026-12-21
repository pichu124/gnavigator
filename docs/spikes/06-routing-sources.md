# Bài thử 6: nguồn dẫn đường thay thế có dùng được ở Hà Nội không?

Trạng thái: **đã đọc tài liệu, chưa chạy tuyến**. Phần chấm 10 tuyến chờ Bình gửi 10 cặp điểm đi–đến và tạo khoá API.

Ngày đọc mọi nguồn trong tài liệu này: **2026-12-21**.

> **Không phải tư vấn pháp lý.** Mọi chỗ đọc điều khoản dưới đây là cách hiểu kỹ thuật của người làm dự án, để quyết định nên thử nguồn nào trước. Trước khi dùng thật, Bình tự đọc nguyên văn điều khoản hiện hành. Nếu cần chắc chắn, hỏi thẳng nhà cung cấp bằng văn bản.

## Câu hỏi và tiêu chí

- Câu hỏi (theo [kế hoạch](../plan.md), bài thử 6): ngoài thông báo Google Maps, có nguồn tuyến nào dùng được cho ô tô và xe máy trên 50cc ở Hà Nội không? Các nguồn được xét: OsmAnd, HERE Routing API v8 (`scooter`, `car`) và Vietmap Route API v4 (`motorcycle`, `car`). OSRM, GraphHopper và Valhalla chỉ là phương án dự phòng.
- Đạt khi: **“Bình chấm ít nhất 8 trên 10 tuyến là đi được và hợp lý; điều khoản không cấm cách dùng dự kiến”**.
- Cách dùng dự kiến: một người dùng cho chính mình, không phát hành, không thu tiền. Điện thoại tính tuyến, bám tuyến và cảnh báo tốc độ, camera. Đồng hồ Garmin hiện mũi tên, khoảng cách và tên đường. Đường tuyến có thể được vẽ trên bản đồ riêng của Garmin (`WatchUi.MapView`), không vẽ trên bản đồ của nhà cung cấp.

### Giới hạn khi đọc tài liệu

Môi trường làm bài này **không mở được** các trang sau, vì cấu hình mạng của phiên chặn: `osmand.net`, `docs.here.com`, `www.here.com`, `legal.here.com`, `maps.vietmap.vn`, `graphhopper.com`, `docs.graphhopper.com`, `www.openstreetmap.org`, `osmfoundation.org`.

- **OsmAnd, OSRM, GraphHopper, Valhalla:** đã đọc thẳng mã nguồn và giấy phép trên GitHub. Phần này đáng tin.
- **HERE, Vietmap, GraphHopper bản dịch vụ, ODbL:** chỉ đọc được đoạn trích do công cụ tìm kiếm trả về, không phải nguyên văn. Các ý này được ghi “(đoạn trích tìm kiếm)”. Coi chúng là manh mối cần kiểm lại, chưa phải kết luận.

Ý nào không tìm được nguồn thì ghi **chưa rõ**.

## Bảng tóm tắt

| Nguồn | Được dùng cho dẫn đường từng lượt rẽ trong app cá nhân? | Được vẽ tuyến lên bản đồ Garmin? | Được lưu kết quả bao lâu? | Chi phí với ~20 tuyến/ngày | Xe máy | Giới hạn tốc độ |
|---|---|---|---|---|---|---|
| **OsmAnd** (AIDL API) | Có. API sinh ra cho việc này; mã GPLv3, dữ liệu OSM theo ODbL | API **không trả** hình học tuyến (`calculateRoute` trả `false`). Nếu lấy được tuyến bằng cách khác thì ODbL cho phép vẽ, kèm ghi công | Không giới hạn (dữ liệu mở, chạy offline) | 0 đ | Có, hồ sơ `motorcycle` | Không có trong sự kiện rẽ. Có thể đọc giá trị widget dưới dạng chuỗi (chưa thử) |
| **HERE** Routing v8 | **Rủi ro cao.** Theo đoạn trích tìm kiếm, gói Base loại trừ “Asset Management”: tính tuyến cho một “Asset”, mà Asset có thể là người dùng app, và gửi “Safety Enhancement Alerts” | Chưa rõ. Theo đoạn trích tìm kiếm, không thấy điều cấm rõ ràng như của Google | Tối đa 30 ngày (Platform Terms, đoạn trích tìm kiếm) | Lượng gọi nằm trong hạn mức miễn phí (số liệu các nguồn mâu thuẫn). Nhưng cách dùng có thể không được phép ở gói miễn phí | Có, `transportMode=scooter` | Có, `spans=maxSpeed` (`speedLimit` đã lỗi thời). Độ phủ ở Việt Nam chưa rõ |
| **Vietmap** Route v4 | Chưa rõ (chưa đọc được điều khoản) | Chưa rõ | Chưa rõ | Dùng thử 60.000 transaction. Sau đó 50 đ/transaction, tức khoảng 30.000–60.000 đ/tháng (đoạn trích tìm kiếm) | Có, `vehicle=motorcycle` | Trang tổng quan nói có dữ liệu biển báo, tốc độ, camera. Không rõ trường nào trong phản hồi chứa giá trị |
| **GraphHopper** dịch vụ, gói Free | Gói Free chỉ cho dùng phi thương mại, 500 credit/ngày (đoạn trích tìm kiếm) | Chưa rõ | Chưa rõ | 0 đ | **Không**: gói Free chỉ có `car`, `bike`, `foot` (đoạn trích tìm kiếm) | Chưa rõ |
| **OSRM / GraphHopper / Valhalla** tự dựng | Có (BSD-2 / Apache-2.0 / MIT, dữ liệu ODbL) | Có, kèm ghi công OSM | Không giới hạn | Tốn máy chủ, **trái quyết định số 5** của kế hoạch | OSRM: không có sẵn. GraphHopper: mô hình `motorcycle.json`. Valhalla: `motor_scooter`, `motorcycle` (BETA) | Theo thẻ `maxspeed` của OSM |

## 1. OsmAnd, qua API cho app khác (AIDL)

Nguồn đã đọc: mã nguồn trên GitHub, nhánh `master` ở commit `330618d7f1` (2026-12-20) và nhánh phát hành mới nhất `r5.5` ở commit `b6a489f94b` (2026-12-18). Trang hướng dẫn [osmand.net/docs/technical/osmand-api-sdk](https://osmand.net/docs/technical/osmand-api-sdk/) **không mở được**.

**Bắt đầu dẫn đường**

- App khác gọi được `navigate(NavigateParams)`, truyền điểm đi, điểm đến và `profile`. [`IOsmAndAidlInterface.aidl`](https://github.com/osmandapp/OsmAnd/blob/master/OsmAnd-api/src/net/osmand/aidlapi/IOsmAndAidlInterface.aidl) liệt kê các giá trị của `profile`: `"default", "car", "bicycle", "pedestrian", "aircraft", "boat", "hiking", "motorcycle", "truck"`.
- Cùng tệp đó còn có `navigateSearch`, `navigateGpx`, `pauseNavigation`, `resumeNavigation`, `stopNavigation` và `muteNavigation`.
- OsmAnd chỉ phục vụ app đã được bật trong mục “Connected apps” và đã được cấp nhóm quyền của phương thức ([`OsmandAidlServiceV2.getApi`](https://github.com/osmandapp/OsmAnd/blob/master/OsmAnd/src/net/osmand/aidl/OsmandAidlServiceV2.java)).

**Nhận sự kiện dẫn đường**

- Đăng ký bằng `registerForNavigationUpdates(ANavigationUpdateParams, IOsmAndAidlCallback)`. Callback `updateNavigationInfo(ADirectionInfo)` được gọi mỗi khi dữ liệu dẫn đường thay đổi. Xem [`IOsmAndAidlCallback.aidl`](https://github.com/osmandapp/OsmAnd/blob/master/OsmAnd-api/src/net/osmand/aidlapi/IOsmAndAidlCallback.aidl) và hàm [`registerForNavigationUpdates` trong `OsmandAidlApi`](https://github.com/osmandapp/OsmAnd/blob/master/OsmAnd/src/net/osmand/aidl/OsmandAidlApi.java).
- Các trường của [`ADirectionInfo`](https://github.com/osmandapp/OsmAnd/blob/master/OsmAnd-api/src/net/osmand/aidlapi/navigation/ADirectionInfo.java):

  | Trường | Ý nghĩa | Có ở nhánh `r5.5`? |
  |---|---|---|
  | `distanceTo` | mét tới chỗ rẽ kế tiếp. Khi lệch tuyến: độ lệch | có |
  | `turnType` | mã rẽ theo [`TurnType`](https://github.com/osmandapp/OsmAnd/blob/master/OsmAnd-java/src/main/java/net/osmand/router/TurnType.java): 1 C (đi thẳng), 2 TL (rẽ trái), 3 TSLL (chếch trái), 4 TSHL (rẽ gắt trái), 5 TR (rẽ phải), 6 TSLR (chếch phải), 7 TSHR (rẽ gắt phải), 8 KL (đi bên trái), 9 KR (đi bên phải), 10 TU (quay đầu), 11 TRU (quay đầu phải), 12 OFFR (lệch tuyến), 13 RNDB (vòng xuyến), 14 RNLB (vòng xuyến đi trái) | có |
  | `isLeftSide` | giao thông đi bên trái | có |
  | `exitNumber`, `turnAngle`, `lanes` | lối ra vòng xuyến, góc rẽ, làn | **không** |
  | `streetName` | tên đường, số hiệu hoặc hướng đi sau chỗ rẽ | **không** |
  | `leftTime`, `leftDistance` | giây và mét còn lại tới đích, dùng để tính giờ đến | **không** |

- Các trường in đậm “không” mới được thêm ở [commit 98acf7d2 ngày 2026-11-27](https://github.com/osmandapp/OsmAnd/commit/98acf7d20368749d1089086c78e25f0f9442ea87). Nhánh phát hành [`r5.5`](https://github.com/osmandapp/OsmAnd/blob/r5.5/OsmAnd-api/src/net/osmand/aidlapi/navigation/ADirectionInfo.java) chưa có chúng. App OsmAnd đang phát hành vì vậy có thể chỉ trả khoảng cách và loại rẽ. Bản nào trên Google Play hoặc F-Droid có các trường mới thì **chưa rõ**.
- Tên đường và giờ đến khi chưa có các trường mới. Hai đường thay thế dưới đây đều **chưa thử**:
  - `registerForVoiceRouterMessages` trả danh sách lệnh giọng nói `cmds`, `played` ([`OnVoiceNavigationParams`](https://github.com/osmandapp/OsmAnd/blob/master/OsmAnd-api/src/net/osmand/aidlapi/navigation/OnVoiceNavigationParams.java)). Định dạng chuỗi lệnh chưa rõ.
  - `getMapWidgetValues` trả giá trị các widget đang bật trên màn hình, dưới dạng chuỗi (`id`, `title`, `value`) ([`AMapWidgetValue`](https://github.com/osmandapp/OsmAnd/blob/master/OsmAnd-api/src/net/osmand/aidlapi/info/AMapWidgetValue.java), có từ [commit 6bb49bef ngày 2026-10-06](https://github.com/osmandapp/OsmAnd/commit/6bb49befa2)). Đây cũng có thể là cách đọc giới hạn tốc độ OsmAnd đang hiện, phải gọi định kỳ để lấy.

**Hình học tuyến**

- API có `calculateRoute(CalculateRouteParams)`, nhưng bản AIDL v2 cài đặt nó bằng `return false`, cả ở `master` lẫn `r5.5` ([`OsmandAidlServiceV2`](https://github.com/osmandapp/OsmAnd/blob/master/OsmAnd/src/net/osmand/aidl/OsmandAidlServiceV2.java)).
- Không thấy phương thức nào trả danh sách điểm của tuyến đang dẫn. `getGpxPoints` chỉ đọc tệp GPX hoặc vết đang ghi.
- Kết luận: **qua API không lấy được đường tuyến để vẽ lên đồng hồ**. Đồng hồ vẫn hiện được mũi tên và khoảng cách.

**Xe máy**

- Hồ sơ `motorcycle` là hồ sơ dẫn xuất từ hồ sơ `car` ([`routing.xml`](https://github.com/osmandapp/OsmAnd-resources/blob/master/routing/routing.xml): `derivedProfiles="default,truck,motorcycle"`). Nó tôn trọng thẻ `motorcycle=no` và `oneway:motorcycle`.
- Đường cao tốc (`motorway`) **không bị tránh** nếu OSM không gắn `motorcycle=no`. Đường trên cao và đường cao tốc ở Hà Nội cấm xe máy, nên phải kiểm tra trong 10 tuyến. Bài thử 7 đo được chỉ 12% km đường chính nội đô có thẻ phương tiện ([07-free-data.md](07-free-data.md)).

**Giấy phép, điều khoản**

- Mã OsmAnd theo GPLv3 ([LICENSE](https://github.com/osmandapp/OsmAnd/blob/master/LICENSE)). Mô-đun `OsmAnd-api` nằm trong repo đó. Dùng cá nhân, không phát hành thì GPL không đặt thêm nghĩa vụ. Repo [osmand-api-demo](https://github.com/osmandapp/osmand-api-demo) **không có tệp LICENSE**.
- Dữ liệu là OpenStreetMap theo ODbL. Theo đoạn trích tìm kiếm từ [trang ghi công của OSMF](https://osmfoundation.org/wiki/Attribution) và [FAQ giấy phép](https://osmfoundation.org/wiki/Licence_and_Legal_FAQ), khi dùng công khai phải ghi “© OpenStreetMap contributors”, kèm liên kết tới openstreetmap.org/copyright. Dùng riêng tư thì thường không được coi là dùng công khai. Vẫn nên hiện dòng ghi công trong màn hình “Giới thiệu” của app.
- Không tìm được điều khoản riêng cho việc dùng API (trang osmand.net không mở được): **chưa rõ**.

**Checklist OsmAnd**

- Dẫn đường từng lượt rẽ trong app cá nhân: **được**.
- Vẽ lên bản đồ Garmin: dữ liệu thì được, nhưng **API không đưa ra hình học tuyến**.
- Thời hạn lưu: không giới hạn.
- Chi phí: 0 đ. Giới hạn của bản miễn phí trên Google Play (nếu có) chưa rõ.

## 2. HERE Routing API v8

Không mở được docs.here.com, here.com hay legal.here.com. Mọi ý trong mục này là **đoạn trích tìm kiếm**.

**Hạn mức miễn phí: chưa rõ, các nguồn mâu thuẫn**

- [Trang giá HERE](https://www.here.com/get-started/pricing) (bản lưu được công cụ tìm kiếm ghi là cũ khoảng 851 ngày) có bảng riêng cho “Routing scooter / two wheel”: miễn phí 0–5.000 transaction, rồi 5.001–200.000 với giá €2,33 cho mỗi 1.000. Mỗi request tính một transaction.
- Các trang bên thứ ba ghi 30.000/tháng cho routing ô tô không giao thông, 250.000/tháng hoặc 5.000/ngày ([apio.sh](https://apio.sh/apis/here-routing), [placematic](https://placematic.com/here-location-services/here-pricing/)).
- Kế hoạch đang trích “1.000 yêu cầu miễn phí mỗi ngày” từ developers.here.com/plans. Con số này **chưa khớp** với các nguồn trên. Phải kiểm lại trên trang giá khi Bình đăng ký.
- Nhóm giá của `scooter`: các nguồn đều xếp `scooter` vào nhóm **riêng, đắt hơn** car, bicycle và pedestrian. Ví dụ [apio.sh](https://apio.sh/apis/here-routing) ghi €0,0022 mỗi transaction, so với €0,00066 cho routing thường.

**Phần loại trừ của gói Base**

Nguồn: [here.com/get-started/pricing/base-plan-restrictions](https://www.here.com/get-started/pricing/base-plan-restrictions), bản lưu được ghi là cũ khoảng 661 ngày.

- “Asset Management” là việc cung cấp **một hoặc tất cả** các chức năng sau cho một “Asset”:
  1. định vị, theo dõi hoặc hiện Asset trên bản đồ;
  2. **tính tuyến**;
  3. phân tích;
  4. **“Safety Enhancement Alerts”**: cảnh báo nguy hiểm trên đường cho tài xế, ví dụ người đi bộ sắp tới, xe phía trước phanh, ổ gà.
- “Asset” được định nghĩa rộng: người, vật nuôi, thiết bị, hàng hoá, phương tiện, xe… được quản lý bằng dịch vụ HERE. Một đoạn trích nói Asset gồm cả **người dùng của chính app**. Một lượt tìm khác không xác nhận được đúng cụm từ đó, nên ý này **cần đọc nguyên văn**.
- Các trường hợp loại trừ không được dùng ở gói Limited/Base, muốn dùng phải liên hệ HERE.
- Áp vào app này: tính tuyến cho Bình là “route calculations” cho một người. Cảnh báo tốc độ và camera *có thể* bị coi là Safety Enhancement Alerts, dù ví dụ trong định nghĩa là người đi bộ, xe phanh và ổ gà. Theo cách đọc này, **cách dùng dự kiến nhiều khả năng rơi vào phần loại trừ**. Chưa coi đây là kết luận vì chưa đọc nguyên văn. Cách chắc nhất là hỏi HERE bằng văn bản.

**Điều khoản nền tảng (Platform Terms)**

- Phiên bản: trang legal.here.com ghi ngày hiệu lực 2020-10-14. Có bản lưu tháng 11/2021 và 09/2023 ([2023](https://www.here.com/en-gb/terms/here-platform-terms-september-2023), [2021](https://www.here.com/en-gb/terms/here-platform-terms-november-2021)). Bản nào đang áp dụng thì **chưa rõ**.
- Lưu trữ: không được cache hoặc lưu ngoài nền tảng quá **30 ngày** kết quả có nội dung HERE. Ngoại lệ là thử nghiệm nội bộ, đánh giá, lưu hồ sơ pháp lý. Ngoài ra chỉ được cache trong phạm vi header HTTP cho phép.
- Vẽ trên bản đồ không phải HERE: không tìm thấy điều cấm rõ ràng. Một [bài so sánh của bên thứ ba](https://www.geocod.io/compare-geocoding-services/here-geocoding-vs-geocodio-comparison) cho rằng được chồng lớp nếu phân biệt được nguồn HERE và có ghi công. Kết luận: **chưa rõ**.
- Dẫn đường từng lượt rẽ: không tìm thấy điều cấm trong Routing API. Phản hồi có “turn-by-turn guidance instructions” ([API overview](https://docs.here.com/routing/reference/routing-v8-api-overview)). Riêng HERE **SDK** chỉ có dẫn đường từng lượt rẽ ở bản Navigate ([feature list](https://docs.here.com/here-sdk/docs/android-introduction-feature-list)). Chi tiết này không áp dụng cho REST API.

**Kỹ thuật**

- `transportMode` gồm car, truck, pedestrian, scooter, bicycle, taxi, bus, privateBus. `scooter` có tham số `scooter[allowHighway]` và `vehicle[engineSizeCc]`, và chỉ hỗ trợ `routingMode=fast` ([transport modes](https://docs.here.com/routing/docs/routing-v8-transport-modes-overview), [calculate routes](https://docs.here.com/routing/reference/routing-api-v8-calculateroutes), [blog scooter](https://www.here.com/developer/blog/scooter-routing-with-here-routing-api)).
- Giới hạn tốc độ: dùng `spans=maxSpeed`, kèm `return=polyline`. `speedLimit` đã **lỗi thời** ([POST reference](https://docs.here.com/routing/reference/routing-api-v8-calculateroutespost)). Giá trị tính bằng m/s, hoặc chuỗi `"unlimited"` ([light commercial vehicle](https://docs.here.com/routing/docs/routing-v8-light-commercial-vehicle-routing)).
- Có giới hạn tốc độ cho Việt Nam không: **chưa rõ**. Không tìm thấy bảng phủ theo quốc gia. Một [trang đại lý](https://www.europa.uk.com/map-data/here-maps/country/?cc=vn) liệt kê “speed limits” cho bản đồ HERE Việt Nam, nhưng đó là nguồn bên thứ ba.

**Checklist HERE**

- Dẫn đường từng lượt rẽ trong app cá nhân: **có thể bị loại ở gói miễn phí** (Asset Management). Cần nguyên văn hoặc xác nhận của HERE.
- Vẽ lên bản đồ Garmin: chưa rõ.
- Thời hạn lưu: tối đa 30 ngày.
- Chi phí: khoảng 600 tuyến/tháng, thêm các lần tính lại. Lượng này nằm trong mọi con số hạn mức miễn phí ở trên. Nếu phải trả theo bảng scooter cũ thì cỡ €1–3/tháng. Nhưng **gói miễn phí có thể không cho phép cách dùng này**. Giá gói có phép thì chưa rõ.

## 3. Vietmap Route API v4

Không mở được maps.vietmap.vn. Mọi ý trong mục này là **đoạn trích tìm kiếm** hoặc mã của bên thứ ba.

**Giá và dùng thử**

- Theo [trang Maps API](https://vietmap.vn/maps-api) và [maps.vietmap.vn/web](https://maps.vietmap.vn/web): 60.000 transaction miễn phí, trị giá khoảng 3.000.000 đ, không cần thẻ.
- Giới hạn theo ngày khi dùng thử mâu thuẫn giữa hai trang: Routing 250 transaction/ngày trong 1 tháng, hay 1.500/ngày. Phải kiểm lại.
- Trả sau theo bậc: 50 đ/transaction cho 1–500.000 transaction, giảm dần tới 24 đ. Trả trước được chiết khấu 15%.
- Cách tính Routing: ⌊số điểm dừng / 5⌋ + 1 transaction mỗi request. Tuyến hai điểm tính 1 transaction.
- Mức tối thiểu mỗi tháng, nếu có: chưa rõ.

**Điều khoản**

- **Không tìm được** điều khoản sử dụng Maps API. Chưa rõ các điểm sau:
  - được dẫn đường từng lượt rẽ không;
  - được vẽ lên bản đồ khác không;
  - được lưu bao lâu;
  - được dùng cá nhân không.
- Liên quan, nhưng không trả lời các câu trên:
  - [Chính sách bảo mật](https://lbs.vietmap.vn/en/privacy-policy-of-vietmap) nhắc tới một “Terms of Use”.
  - Tài liệu Tilemap yêu cầu giữ dòng ghi công trên bản đồ ([tilemap](https://tools.vietmap.vn/playground/en/tilemap)).
  - Nơi liên hệ đăng ký khoá: maps.info@vietmap.vn, hoặc Zalo OA “Vietmap Solutions” ([overview](https://maps.vietmap.vn/docs/map-api/overview/)).

**Kỹ thuật**

- Route v4 có hồ sơ xe máy và ô tô, có xe tải, container và phí cầu đường theo trạm ([v4 tiếng Việt](https://maps.vietmap.vn/docs/vi/map-api/route-version/route-v4/), [v1.1 legacy](https://maps.vietmap.vn/docs/map-api/route/)). Có `annotations=toll` ([route tolls](https://maps.vietmap.vn/docs/map-api/route-tolls/)).
- Các trường trong phản hồi. **Chưa đọc được tài liệu chính thức của v4**; các trường dưới đây lấy từ mã client của bên thứ ba gọi `https://maps.vietmap.vn/api/route/v4` ([blueband-map](https://github.com/LordierClaw/blueband-map/blob/HEAD/packages/BlueBandKit/Sources/BlueBandMapCore/VietmapRoute.swift), [road-to-school](https://github.com/min-life/road-to-school/blob/HEAD/api/src/trips/vietmap-navigation.service.ts)) và từ [gói npm chính thức `@vietmap/vietmap-api` 1.1.2](https://www.npmjs.com/package/@vietmap/vietmap-api) (gói này gọi v1.1):
  - `paths[].points`: polyline mã hoá (`points_encoded=true`);
  - `paths[].distance`, `paths[].time`;
  - `instructions[]` gồm `distance`, `time`, `sign`, `text`, `street_name`, `interval`, `heading`.
- Mã `sign` có vẻ theo quy ước GraphHopper ([`Instruction.java`](https://github.com/graphhopper/graphhopper/blob/master/web-api/src/main/java/com/graphhopper/util/Instruction.java)): −3 rẽ gắt trái, −2 trái, −1 chếch trái, 0 đi thẳng, 1 chếch phải, 2 phải, 3 gắt phải, 4 tới đích, 5 tới điểm giữa, 6 vòng xuyến, −7/7 đi bên trái/phải, −8/8/−98 quay đầu. Theo một client bên thứ ba, số lối ra vòng xuyến chỉ có trong chuỗi `text`. **Phải xác nhận bằng phản hồi thật.**
- Giới hạn tốc độ: trang tổng quan nói dữ liệu biển báo gồm biển, giới hạn tốc độ và vị trí camera, “đưa ra qua routing và navigation” ([overview](https://maps.vietmap.vn/docs/map-api/overview/)). Trường nào chứa giá trị thì **chưa rõ**.
- Giao thông: kế hoạch ghi có mức kẹt xe theo đoạn. Lần đọc này không xác nhận được (chưa rõ).

**Checklist Vietmap**

- Dẫn đường từng lượt rẽ: chưa rõ.
- Vẽ lên bản đồ Garmin: chưa rõ.
- Thời hạn lưu: chưa rõ.
- Chi phí: dùng thử đủ cho bài thử. Sau đó khoảng 600–1.200 transaction/tháng × 50 đ ≈ 30.000–60.000 đ/tháng. Mức này trái mục tiêu 0 đồng (quyết định số 6), trừ khi Bình chấp nhận.

## 4. Phương án dự phòng: OSRM, GraphHopper, Valhalla

**Giấy phép**

- OSRM: BSD-2 ([LICENSE.TXT](https://github.com/Project-OSRM/osrm-backend/blob/master/LICENSE.TXT)).
- GraphHopper: Apache-2.0 ([LICENSE.txt](https://github.com/graphhopper/graphhopper/blob/master/LICENSE.txt)).
- Valhalla: MIT ([COPYING](https://github.com/valhalla/valhalla/blob/master/COPYING)).
- Cả ba dùng dữ liệu OSM theo ODbL. Được vẽ lên bất kỳ bản đồ nào, lưu không giới hạn, kèm ghi công OSM.

**Hồ sơ xe máy**

- OSRM: thư mục `profiles/` chỉ có `car.lua`, `bicycle.lua`, `foot.lua`, không có hồ sơ xe máy sẵn. Phải tự viết.
- GraphHopper: có [`motorcycle.json`](https://github.com/graphhopper/graphhopper/blob/master/core/src/main/resources/com/graphhopper/custom_models/motorcycle.json). Mô hình này dựa trên `car_access` và chỉ giảm ưu tiên `MOTORWAY`/`TRUNK` (×0,1), **không cấm**. Muốn hợp luật Việt Nam phải sửa.
- Valhalla: có `motor_scooter` (mặc định tránh đường cấp cao, tôn trọng `moped`/`motor_scooter`, `top_speed` 20–120 km/h) và `motorcycle` (BETA) ([api-reference](https://github.com/valhalla/valhalla/blob/master/docs/docs/api/route/api-reference.md)).

**Công sức**

- Tự dựng máy chủ **trái quyết định số 5** (“không dựng máy chủ, không tự vận hành bộ tìm đường”).
- Chạy bộ tìm đường ngay trên điện thoại thì không cần máy chủ, nhưng phải tự đóng gói dữ liệu, tự bám tuyến và tự sinh chỉ dẫn. OsmAnd đã làm sẵn tất cả những việc đó. Hiện trạng các thư viện tìm đường trên Android của GraphHopper và Valhalla: chưa rõ, chưa tìm hiểu.

**GraphHopper bản dịch vụ, gói Free** (đoạn trích tìm kiếm)

- 500 credit/ngày, chỉ cho dùng phi thương mại ([pricing](https://www.graphhopper.com/pricing/)). Một nguồn bên thứ ba trích điều khoản khác hẳn ([apio.sh](https://apio.sh/apis/graphhopper)).
- Gói Free chỉ có `car`, `bike`, `foot` ([routing API](https://docs.graphhopper.com/openapi/routing-api)). Không có `scooter`, nên **không dùng được cho xe máy**.
- Điều khoản lưu trữ và vẽ lên bản đồ khác: chưa rõ.

## Đề xuất

Thứ tự thử:

1. **OsmAnd trước.**
   - Lợi thế: 0 đ, offline, có hồ sơ xe máy, điều khoản sạch (GPLv3 + ODbL). API được làm ra đúng để app khác nhận sự kiện rẽ.
   - Cần kiểm tra:
     - bản OsmAnd cài được có các trường `streetName`, `leftTime`, `leftDistance` chưa. Nếu chưa, xem `registerForVoiceRouterMessages` hoặc `getMapWidgetValues` có đủ không;
     - hồ sơ `motorcycle` có tránh đường trên cao, cao tốc ở Hà Nội không.
   - Đồng hồ **không vẽ được đường tuyến** từ nguồn này nếu chỉ qua API.
2. **Vietmap v4 thứ hai.**
   - Lợi thế: dữ liệu Việt Nam, có `motorcycle`, trả polyline và chỉ dẫn có `street_name`. Bản dùng thử đủ cho 10 tuyến × 2 loại xe.
   - Điều kiện: Bình đọc và lưu lại điều khoản khi đăng ký. Nếu điều khoản cấm vẽ lên bản đồ khác, hoặc cấm dẫn đường cho người dùng cuối, thì dừng.
   - Về lâu dài sẽ tốn khoảng 30–60 nghìn đồng/tháng.
3. **HERE thứ ba, chỉ sau khi có câu trả lời.**
   - Lợi thế: kỹ thuật tốt nhất cho việc cảnh báo tốc độ (`spans=maxSpeed`).
   - Vướng: định nghĩa “Asset Management” của gói Base có vẻ bao trùm đúng cách dùng dự kiến (tính tuyến cho một người, cảnh báo an toàn).
   - Đề xuất: Bình đọc nguyên văn trang loại trừ và Platform Terms hiện hành. Nếu vẫn mơ hồ, gửi email hỏi HERE trước khi gọi API.
4. **GraphHopper dịch vụ, OSRM, Valhalla:** chỉ dùng làm đối chứng cho ô tô, hoặc khi cả ba nguồn trên trượt. Tự dựng máy chủ cần Bình đổi quyết định số 5.

Lưu ý cho cổng quyết định: kể cả khi OsmAnd đạt 8/10, hai việc vẫn cần nguồn khác hoặc cách khác:

- vẽ tuyến lên đồng hồ;
- có giới hạn tốc độ dạng số (OsmAnd chỉ có widget dạng chuỗi).

## Việc còn lại

- **Bình gửi 10 cặp điểm đi–đến quen.** Mỗi cặp ghi: ô tô hay xe máy, giờ hay đi, tuyến Bình vẫn đi. Sẽ chạy mỗi cặp với OsmAnd (`car`, `motorcycle`) và Vietmap (`car`, `motorcycle`), cùng HERE (`car`, `scooter`) nếu được phép. Kết quả so với tuyến Google Maps đề xuất cùng lúc.
- **Mở mạng hoặc Bình tự đọc** các trang không mở được: osmand.net, docs.here.com, www.here.com, legal.here.com, maps.vietmap.vn, graphhopper.com, openstreetmap.org, osmfoundation.org. Khi đọc, ghi lại ngày hiệu lực hoặc phiên bản của từng văn bản.
- **Khoá API do Bình tự tạo:** tài khoản dùng thử Vietmap, và tài khoản HERE nếu qua được bước trên. Khoá chỉ đặt trong biến môi trường hoặc `local.properties` trên máy, **không bao giờ commit vào repo**, không dán vào chat.
- **Đọc điều khoản Vietmap khi đăng ký:** dẫn đường từng lượt rẽ, vẽ lên bản đồ khác, thời hạn lưu, dùng cá nhân. Hỏi maps.info@vietmap.vn nếu không có văn bản công khai.
- **HERE:** đọc nguyên văn định nghĩa “Asset Management” và “Safety Enhancement Alerts”. Nếu cần, hỏi HERE bằng văn bản. Xác nhận hạn mức miễn phí hiện hành, rồi sửa con số “1.000 yêu cầu/ngày” trong kế hoạch.
- **OsmAnd:**
  - cài OsmAnd và tải bản đồ Việt Nam;
  - bật app của dự án trong “Connected apps”;
  - xem phiên bản đã cài có các trường mới của `ADirectionInfo` không;
  - thử `getMapWidgetValues` với widget giới hạn tốc độ và tên đường;
  - chạy thử hồ sơ `motorcycle` qua một đoạn đường trên cao.
- **Vietmap:** xác nhận trường giới hạn tốc độ và giao thông trong phản hồi thật, và bảng mã `sign`.
