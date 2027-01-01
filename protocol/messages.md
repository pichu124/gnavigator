# Thông điệp điện thoại–đồng hồ

Phiên bản 1. Mỗi thông điệp là từ điển khoá ngắn, gửi qua Connect IQ Mobile SDK. Bảng tổng quát ở
[`docs/plan.md`](../docs/plan.md), mục "Giao thức điện thoại–đồng hồ". Trang này ghi các trường đã chốt.

Trường chung: `v` phiên bản giao thức (số), `k` loại thông điệp (chữ).

Khi `g` và `s` cùng chờ, điện thoại gộp thành một thông điệp `k` = `g` mang đủ khoá của cả hai (từ 0.5.6), để đường truyền
chậm vẫn đủ lượt cho cả chỉ đường lẫn vị trí.

## `g` dẫn đường (điện thoại → đồng hồ)

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `m` | chữ 1 ký tự | kiểu bước: `S` đi thẳng, `L` rẽ trái, `R` rẽ phải, `U` quay đầu, `O` vòng xuyến, `M` nhập vào đường chính, `C` hai nhánh nhập làm một, `D` điểm đến, `?` không rõ |
| `d` | số | mét tới bước kế tiếp; `-1` khi đang tới |
| `n` | chữ | tên hiện trên đồng hồ: tên đường, hoặc đường đang hướng tới, hoặc điểm đến; khi app tự dẫn mà sau chỗ rẽ này 80 m đã có việc tiếp thì thêm ", rồi rẽ trái" (rẽ phải, quay đầu, vòng xuyến, tới nơi). Câu viết là "rồi vòng xuyến" cho vừa mặt đồng hồ; đọc thành tiếng thì là "rồi vào vòng xuyến" |
| `e` | số | giờ đến, tính bằng phút trong ngày (0–1439); có thể thiếu, khi đó đồng hồ không hiện (không giữ số cũ) |
| `rm` | số | quãng còn lại (m); có thể thiếu, như `e`. Đang lệch tuyến thì cả hai là -1: không hiện |
| `rs` | số | thời gian còn lại (giây); có thể thiếu |
| `st` | số | số của chỗ rẽ: mỗi chỗ một số, không lặp lại. Nhờ nó đồng hồ phân biệt hai chỗ rẽ cùng kiểu, cùng tên sát nhau, và không rung hai lần cho một chỗ. Google Maps dẫn thì điện thoại tự đoán khi nào sang chỗ mới (`TurnAlerts`). Không có ở điện thoại từ 0.8.11 trở về trước và khi đang tìm lại đường |
| `ra` | số | chỉ có với `m` = `O`, khi app tự dẫn: hướng ra khỏi vòng xuyến so với hướng vào, độ, -180..180, dương là bên phải, `0` thẳng, `180` ngoặt phải ngay lối đầu, `-180` đi gần hết vòng để quay đầu. Không có (Google Maps dẫn) thì là ra bên phải |

Xe vào vòng từ phía dưới hình, đi ngược chiều kim đồng hồ (`link/Ring.kt`). Góc đo trên đoạn đường cách vòng 20–60 m, vì sát vòng đường thường toè ra
(`RouteBuilder.ringAngle`). Đồng hồ chưa chào `x` = 1 chỉ có hình ra bên phải, nên điện thoại không gửi `ra`, và khi lối ra không ở bên phải thì đổi `m`: lệch dưới 15 độ là
`S`, trên 165 độ là `U`, bên trái là `L`.

Ví dụ: `{"v":1,"k":"g","m":"R","d":250,"n":"Nguyễn Thị Minh Khai","e":458,"rm":4000,"rs":660}`

Khi đi lệch và đang tìm tuyến mới: `"m":"?","d":-1,"n":"Đang tìm lại đường"`; đồng hồ hiện dấu `?` và dòng chữ đó, không hiện "Đang tới".

Phía điện thoại: `GuidanceMessage.build` (android/app, gói `gmaps`). Phía đồng hồ: `NavState.apply` (watch/source).

## `s` tốc độ (điện thoại → đồng hồ)

Gửi trong lúc lái, kể cả khi không đặt điểm đến: ngay khi đổi giới hạn, tên đường hay trạng thái vượt; còn lại
khoảng 1 giây một lần khi xe chạy (đứng yên thì thưa hơn). Phía điện thoại: `SafetyEngine` (gói `safety`). Màn mẫu dùng các khoá này trong thông điệp `g` cho gọn.

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `lim` | số | giới hạn tốc độ (km/h); `0` = không rõ |
| `c` | số | độ tin cậy: `0` không rõ, `1` mặc định theo loại đường, hoặc chưa chắc đang ở đường nào (khi đó `lim` là mức thấp, `o` tính theo mức cao), `2` OSM hoặc Bình xác nhận |
| `o` | đúng/sai | đang vượt |
| `cam` | số | mét tới camera phía trước; `-1` = không có |
| `cu` | số | như `cam`, cho camera chưa chắc chắn (dự kiến lắp, hoặc vị trí ước); chỉ khác `-1` khi `cam` là `-1`. Vẽ kiểu khác, rung theo cùng luật với camera chắc chắn. Bản đồng hồ 0.3.0 trở về trước bỏ qua khoá này |
| `cs` | bool | chỉ có mặt khi thứ ở `cu` là chỗ hay phạt tốc độ (theo thông báo của công an), không phải camera. Bản đồng hồ chưa biết khoá này thì vẽ như `cu` |
| `kmh` | số | tốc độ hiện tại theo GPS điện thoại; `-1` = không có vị trí dùng được (hầm, tắt Vị trí), khi đó `cam` = `cu` = `-1`, `o` sai, và đồng hồ hiện "Mất GPS" |
| `rn` | chữ | tên đường đang đi; rỗng nếu không rõ |
| `y`, `x` | số | vị trí xe: vĩ độ, kinh độ, đơn vị 1/100000 độ (từ 0.5.6); vắng khi mất GPS mà chưa từng có vị trí |
| `h` | số | hướng đang đi, độ, `0` = bắc, theo chiều kim đồng hồ; `-1` = chưa rõ |
| `w` | số | vị trí này đã cũ khoảng bao nhiêu mili giây khi tới đồng hồ (`Relay` ước từ thời gian chờ và thời gian gửi); đồng hồ đẩy xe tới thêm chừng ấy |

## `a` cảnh báo (điện thoại → đồng hồ)

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `p` | chữ 1 ký tự | kiểu rung: `L` `R` `U` `O` `D` `?` như trường `m` của `g`; `K` camera phía trước; `V` đang vượt tốc độ |
| `t` | số | chỉ có khi báo rẽ hoặc tới nơi: `0` báo sớm, `1` báo sát. Đồng hồ mới tự rung mốc sát từ `g` gần nhất, nên cần biết để không rung hai lần cho một bước; đồng hồ cũ bỏ qua |
| `st` | số | đi cùng `t`: báo cho chỗ rẽ nào, như `st` của `g` |

Rẽ báo hai lần: còn 300 m và còn 50 m, chạy nhanh thì sớm hơn (20 giây và 4,5 giây trước chỗ rẽ); điểm đến chỉ báo lúc tới (`TurnAlerts`). `V` khi vượt từ 5 km/h trong 2 giây,
nhắc lại sau 15 giây. `K` khi còn 300 m, chỉ với camera đo tốc độ hoặc khi đang vượt; chỗ hay phạt tốc độ thì ngay khi vừa thấy (500 m) vì vị trí chỉ gần đúng.

Hai rung tới sát nhau thì đồng hồ rung xong kiểu trước, nghỉ một chút, rồi mới tới kiểu sau (báo rẽ trước); lần gọi rung sau vốn cắt ngang lần trước.

## `p` camera quanh đây (điện thoại → đồng hồ)

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `q` | mảng số | tối đa 24 điểm trong 2 km quanh quãng xe sắp đi: vĩ độ, kinh độ xen kẽ, đơn vị 1/100000 độ, gần trước. Chỉ có camera chắc chắn |

Quãng sắp đi là quãng xe chạy trong lúc gửi 8 tin, thẳng theo hướng đi. Gửi lại khi trong 700 m quanh quãng đó có camera đồng hồ chưa có, hoặc đã đi 1 km;
không sớm hơn 250 m và không gửi lại danh sách y như cũ.

## `r` hình tuyến (điện thoại → đồng hồ)

**Khi Google Maps dẫn**: thông báo của Google không có hình tuyến, nên điện thoại tự tìm góc rẽ trái/phải sắp tới trên bản đồ của mình
(`route/CornerFinder.kt`: đúng phía, đúng khoảng cách, đúng tên phố, không ngược chiều hay cấm rẽ) và gửi một khúc ngắn từ chỗ đang đi, qua góc,
tới 300 m sau góc. Chỉ gửi từ 300 m trước chỗ rẽ và khi hai lần tìm liền nhau ra cùng một góc; không chắc thì không gửi. Đi qua góc 100 m, đi lệch
hoặc Google tìm lại đường thì gửi `q` rỗng để đồng hồ xoá (`route/GoogleLine.kt`). Số hiệu lấy chung một dãy với tuyến tự tính.

**Khi điện thoại tự tính tuyến**: mỗi lần gửi một khúc từ chỗ đang đi tới
20 km phía trước, rút gọn còn tối đa 240 điểm (`RouteGuide.shapeMessages`) và chia khối 60 điểm; còn dưới 5 km thì điện thoại gửi khúc kế tiếp với số hiệu mới. Đồng hồ vẽ khi đủ mọi khối cùng số hiệu (`Session`, `ChunkBox`).

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `id` | số | số hiệu tuyến; tăng mỗi lần gửi, không lặp giữa các chuyến và các lần chạy app (`RouteIds`: số giây từ 1/1/2020 lúc app chạy, rồi cộng dần). `0` với `q` rỗng: xoá tuyến cũ |
| `i` | số | khối thứ mấy, từ 0 |
| `of` | số | tổng số khối |
| `q` | mảng số | vĩ độ, kinh độ xen kẽ, đơn vị 1/100000 độ |

## `b` bản đồ quanh xe (điện thoại → đồng hồ)

Các con đường quanh xe, để đồng hồ (từ 0.4.0) tự vẽ bản đồ mà không cần GPS hay bản đồ có sẵn của Garmin. Cắt từ `roads.bin`
(OpenStreetMap) bằng `link/NearbyMap.kt`. Có ba lớp, mỗi lớp là một mảnh vuông đặt lệch về phía trước xe, chia khối 120 điểm;
đồng hồ dùng khi đủ mọi khối cùng số hiệu (`Session.onPiece`).

| Lớp | Nửa cạnh | Cắt lại sau | Đường nhỏ nhất | Tối đa |
|---|---|---|---|---|
| `0` gửi đầu tiên khi app đồng hồ vừa mở | như hai dòng dưới | mảnh này sang hết | như hai dòng dưới | 120 điểm (một khối) |
| `0` gần, dưới 60 km/h | 900 m | 300 m | ngõ | 600 điểm |
| `0` gần, từ 60 km/h (về lại khi dưới 45) | 1700 m | 700 m | đường khu dân cư | 480 điểm |
| `1` rộng | 2900 m | 1200 m | đường huyện, đường phố chính | 480 điểm |
| `2` xa (đồng hồ từ 0.5.0) | 8000 m | 2500 m | tỉnh lộ, trục đường chính | 360 điểm |

Chỗ dày đường thì bỏ bớt đường nhỏ ở xa trước. Khi một thông điệp mất hơn 1 giây để gửi thì mỗi mảnh chỉ còn tối đa 240 điểm.

Mảnh phải tới trước khi xe ra khỏi mảnh cũ, nên điện thoại tính xe chạy được bao nhiêu mét trong lúc gửi một tin. Số đó càng lớn thì tâm mảnh
càng lệch tới trước (phía sau xe vẫn đủ một màn), và mảnh sau cắt sớm hơn cột "Cắt lại sau" nếu mảnh đang có sắp không còn che hết màn.
Từ 40 m một tin (80 km/h ở 1,8 giây, 50 km/h ở 2,9 giây; về lại khi dưới 30 m) thì lớp gần dùng cỡ 1700 m, mỗi mảnh chỉ một khối 120 điểm, và chỉ cắt
lại khi sắp hết mảnh. Mảnh đang gửi dở không bị thay, trừ khi nó có tới cũng không còn che hết màn, hoặc là mảnh một khối chưa đi mà lớp đó vừa được xem.

Có tuyến (app tự dẫn, hoặc khúc quanh chỗ rẽ khi Google Maps dẫn) thì mảnh đặt theo tuyến: gom các màn hình dọc quãng sắp đi cho tới khi khung đầy rồi lấy
tâm khung, và giữ trước các đường gần quãng đó. Không có tuyến thì theo hướng thẳng.

Chỉ gửi khi biết app đồng hồ đủ mới: đã nghe lời chào `hi`, hoặc Connect IQ báo
từ bản 4 trở lên. Lớp `2` chỉ gửi khi lời chào gần nhất có `l` từ 3 trở lên, và nhường hai lớp kia đi trước, tối đa 2 phút.

Đồng hồ báo mức nhìn (`z` trong `hi`, `pg`) thì lớp của mức đó (`0`, `1`: gần; `2`: rộng; `3`: xa) đi trước hai lớp kia (lớp rộng chờ tối đa 40 giây,
lớp xa 2 phút), khối đầu của nó đi trước camera (trừ khi đang có tuyến chờ gửi), và khi đường truyền không kịp xe thì riêng nó được 3 khối thay vì 1. Với đồng hồ này, khối nào cũng vẽ riêng được (không nét nào vắt qua hai khối) và khối
đầu giữ những đường đáng nhất, nên đồng hồ dùng ngay khối vừa tới khi mảnh cũ không còn phủ hết màn hoặc ít đường hơn; khối đầu vẽ sau cùng để đường lớn đè lên.

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `l` | số | lớp: `0` gần, `1` rộng, `2` xa |
| `id`, `i`, `of` | số | số hiệu mảnh, khối thứ mấy (từ 0), tổng số khối |
| `y`, `x` | số | gốc của mảnh: vĩ độ, kinh độ, đơn vị 1/100000 độ |
| `r` | số | nửa cạnh của mảnh (m). Có khoá này nghĩa là khối nào cũng vẽ riêng được; không có thì phải đợi đủ khối |
| `u` | số | một đơn vị trong `q` bằng mấy mét; không có thì là 1 |
| `q` | mảng số | mỗi số là một điểm: bit 0–12 là số đơn vị về phía đông + 4096, bit 13–25 là số đơn vị về phía bắc + 4096, bit 26–28 là cấp đường (`0` cao tốc, quốc lộ … `5` ngõ), bit 29 bật ở điểm đầu của một nét |

## `hi` lời chào (đồng hồ → điện thoại)

Khoá `l` là số lớp bản đồ mà app đồng hồ vẽ được (0.4.0 không gửi, tính là 2). App đồng hồ gửi khi vừa mở, và mỗi 10 giây khi trang bản đồ còn thiếu dữ liệu mà cũng không có gì đang tới. Điện thoại gửi lại toàn bộ
trạng thái, vì những gì gửi lúc app đồng hồ chưa mở có thể đã mất. Nếu trước đó chưa nghe app đồng hồ (vừa mở, hoặc quay lại sau `bye`)
thì trong 30 giây sau lời chào, lớp bản đồ gần đi trước camera và tuyến, và mảnh đầu là mảnh nhỏ; không quá một lần mỗi phút.

Khoá `m`: trang bản đồ đang mở (`1`) hay không (`0`), cùng nghĩa với `pg`; không có thì giữ như trước.

Khoá `z`: mức nhìn của trang bản đồ, như trong `pg`.

Khoá `x` = 1: app đồng hồ vẽ được vòng xuyến theo góc ra (`ra`). Điện thoại nhớ `l` và `x` của lời chào gần nhất cho lần sau.

## `pg` trang đang mở (đồng hồ → điện thoại)

Khoá `m`: `1` trang bản đồ đang mở, `0` trang khác. Khi là `0`, bản đồ, tuyến và camera chỉ còn 1 trên 4 lượt gửi (bình thường 1 trên 2), để chỉ dẫn và vị trí tới nhanh hơn.
Khoá `z`: mức nhìn, `0` 250 m, `1` 450 m, `2` 1,5 km, `3` 5 km (từ tâm ra mép màn). Đổi mức thì đồng hồ báo sau 1,5 giây không bấm nữa. Không có (đồng hồ cũ) thì điện thoại chia lượt đều, và
đồng hồ phải đợi đủ khối.
Chưa từng nhận `pg` (đồng hồ cũ) thì coi như đang mở.

## `bye` thoát (đồng hồ → điện thoại)

App đồng hồ sắp thoát, từ đây không rung được; mở lại thì nó gửi `hi`. Điện thoại coi là app đồng hồ không mở.
Tin này có thể rớt, và app đồng hồ chỉ bị app khác che thì không có tin nào (Forerunner 965 không báo cho app biết), nên không nhận `bye` chưa có nghĩa là đồng hồ đang rung được. Sau 3 giây chưa thấy quay lại mà đang
trong chuyến thì đọc "Đồng hồ đã thoát, không còn rung", nếu giọng đọc đang bật.

## `try`, `t`, `tr` đo đường truyền (trang đo của app đồng hồ)

Đồng hồ gửi `try` với `i` = 0; điện thoại trả `t` với `u` là địa chỉ máy chủ nhỏ trên chính điện thoại (`http://127.0.0.1:…/mã ngẫu nhiên`,
`link/SpeedTest.kt`, tự đóng sau 60 giây không ai hỏi). Đồng hồ tải địa chỉ đó 5 lần, rồi gửi `try` với `i` = 1–5, mỗi lần điện thoại trả `t` cùng `i`
và `q` là khối 120 số giống hệt. So thời gian hai cách. Xong thì gửi `tr`, khoá `x` là kết quả bằng chữ, để hiện trong phần kiểm tra của app điện thoại.
Đang dẫn đường hoặc đang cảnh báo thì không đo: điện thoại không trả lời.

## Gọi app đồng hồ mở

Khi bắt đầu một chuyến thật (tuyến riêng, hoặc Google Maps dẫn), điện thoại gọi `openApplication` một lần; đồng hồ hiện câu hỏi, người đeo bấm mới mở. Không gọi khi đã nghe đồng hồ trong 2
phút qua, khi chạy thử, khi đồng hồ nối muộn hơn 2 phút sau lúc bắt đầu, và không lặp lại giữa chuyến (`link/WatchApp.kt`).

## `c` lệnh (điện thoại → đồng hồ)

| Khoá | Kiểu | Ý nghĩa |
|---|---|---|
| `x` | chữ | `end`: hết dẫn đường (Google Maps tắt, hoặc tuyến tự tính đã tới nơi hay bị dừng); đồng hồ xoá đường tuyến, hiện "Hết dẫn đường", hoặc màn tốc độ nếu vẫn đang nhận `s`. `stop`: điện thoại dừng cảnh báo tốc độ |

## Cách gửi

Phía điện thoại (`link/Relay.kt`): bỏ thông điệp giống hệt cái vừa gửi trong 8 giây (quá 8 giây gửi lại để
đồng hồ biết điện thoại còn sống); mỗi lúc chỉ một thông điệp đang gửi, trong lúc chờ chỉ giữ cái mới nhất
của mỗi loại (riêng `a` thì của mỗi nhóm: rẽ, camera `K`, tốc độ `V`, gửi theo thứ tự đó), gửi theo thứ tự `a`, `c`, `g`, `s`, `p`, `r`, `b` (mỗi khối `r`, `b` giữ riêng; sau mỗi lần `g`/`s` thì nhường một lượt cho `p`, `r` hoặc `b`, xem thêm `pg`); cảnh báo chờ quá 4 giây thì bỏ,
riêng báo rẽ sớm (`t` = 0) thì 12 giây, và bỏ ngay khi chỉ dẫn đã sang việc khác.
Chỉ dẫn đầu tiên của một chuyến mà chưa có tuyến nào thì điện thoại gửi kèm `r` số hiệu 0 rỗng, để đồng hồ xoá tuyến còn lại từ trước.
Khi Google Maps im lặng (đứng yên), điện thoại nhắc lại thông điệp `g` (hoặc `s`) cuối sau mỗi 8 giây.
Mọi loại trừ `a`: lần gửi hỏng được gửi lại sau khoảng 2 giây, tối đa 5 lần. Riêng `g` hỏng thì đợi tới khi có thông điệp khác sang được (đường truyền còn chạy), hoặc tới nhịp 8 giây.
Báo rẽ gửi hỏng được gửi lại đúng một lần, nếu chưa quá thời hạn ở trên tính từ lúc phát; rung camera và tốc độ thì không.
Quá 10 giây không có trả lời thì bỏ thông điệp đó và gửi cái kế tiếp. Thư viện không nói trả lời là cho thông điệp nào, nên trả lời đầu tiên sau đó chưa được tính là
đã giao: điện thoại đợi thêm tới 10 giây (có rung đang chờ thì không đợi), có trả lời thứ hai thì theo nó, không có thì gửi lại thông điệp ấy. Đợi ngắn hơn thì
trên đường truyền chậm hai thông điệp đi chồng nhau và chậm dần. Lệnh `c` cũng vậy, tới khi có `g` (với `end`) hoặc `s` (với `stop`) mới.
Khi điện thoại nhắc lại vị trí cũ (mất GPS, đứng yên) thì `w` là tuổi thật của vị trí đó, tối đa 6 giây.
Phía đồng hồ: thông điệp đầu tiên chuyển màn từ dữ liệu mẫu sang dữ liệu thật; quá 15 giây không nhận gì thì dòng
trên cùng hiện "Mất tín hiệu".
