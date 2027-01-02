---
name: cap-nhat-bien-camera
description: Use when quét, cập nhật, làm mới biển báo hoặc camera cho app gnavigator; khi tới hẹn quét hằng tuần; khi hỏi biển hay camera mới gắn, đã tháo; khi dựng, đẩy gói bien-bao.gnav; khi sửa quet_moi.py, tim_go.py, chot.py hay các file trong soat/.
---

# Cập nhật biển báo, camera cho app

**Quy định (người dùng chốt 31/12/2026).** Lần cập nhật gần nhất là mốc, ghi ở `da-quet/moc.json`. Mỗi lần làm đủ:

1. **Ảnh mới so với mốc, cùng vị trí.** Ảnh mới có biển, camera mà mốc không có thì thêm; mốc có mà ảnh mới không còn thì bỏ.
2. **Đọc lại ảnh cũ**, chỉ khi bộ nhận dạng có bản mới hơn mốc: mọi thứ từng bị loại (tìm biển sót) và biển app đang báo mà chưa ai nhìn bằng mắt (tìm biển nhận nhầm). `doc` tự biết khi nào phải làm.

- "Mới" là **mình chưa từng xem**, không phải mới chụp: có ảnh chụp lâu rồi nay mới đăng, Mapillary không cho biết ngày đăng. Các lệnh tự nhớ bằng sổ trong `da-quet/`, đừng lọc theo ngày chụp.
- **Ảnh chụp sau cùng quyết định.** Biển sót tìm thấy trong ảnh 2023 vẫn phải qua phần "Biển bị tháo", nên phần đó luôn làm **sau khi** đã thêm biển vào kho.
- Hỏi Mapillary thì vẫn hỏi mọi ô, vì chỉ có cách đó mới biết chỗ nào có gì mới. Đọc và nhìn bằng mắt thì chỉ phần mới.

`scripts/chot.py` là cửa duy nhất đưa gói lên: thiếu phần nào nó in ra bước cần làm và không ghi gói. Bị từ chối thì làm nốt bước đó. Không tự chép gói vào `goi-app/`, không sửa sổ hay nới ngưỡng trong lệnh để qua cửa. Không kịp làm hết thì giữ `<tạm>` để làm tiếp trong 7 ngày, để app dùng gói cũ, báo người dùng còn thiếu bước nào. "Phần cũ để lần sau" cũng là chưa đủ.

`<kho>` = clone `pichu124/traffic-sign-detector`, `<maps>` = clone `pichu124/maps-collector`, `<tạm>` = thư mục mới ngoài mọi repo, dùng suốt một lần. Mọi lệnh dưới đây là `<tạm>/venv/bin/python scripts/<lệnh>`, chạy từ thư mục skill này. Làm hết không cần hỏi người dùng, trừ khi lệnh dừng.

## Chuẩn bị

1. Lấy bản mới nhất của ba repo; `gh api repos/<repo> --jq .private` của hai repo dữ liệu phải là `true`.
2. `python3 -m venv <tạm>/venv && <tạm>/venv/bin/pip install torch opencv-python-headless pillow requests xlsxwriter osmium`.
3. `curl -L -o <tạm>/roads.bin https://github.com/pichu124/gnavigator/releases/download/dev/roads.bin`.

Lệnh nào bị ngắt hay báo còn chỗ hỏng thì chạy lại đúng lệnh đó, nó làm tiếp phần còn lại. Mapillary có thể trả lỗi mãi ở vài chục chỗ quá nhiều ảnh; `chot.py` cho phép tới 2%.

## Biển mới, và đọc lại ảnh cũ

4. `quet_moi.py quet <kho> <tạm> <maps>` (khoảng 20 phút, chạy nền), rồi `doc <kho> <tạm> <maps>`, `to <kho> <tạm> <maps>`. Khi bộ nhận dạng có bản mới, `doc` đọc lại khoảng 470.000 vật, mất một hai giờ, chạy nền.
5. Nhìn từng tờ. Số ở dưới ảnh, đếm từ 0. Ảnh nhỏ thì mở `<tạm>/anh/<mã>.jpg`.
   - `<tạm>/to-*.png`, biển sẽ thêm: ô xanh là tên loại, các ô sau là biển máy cho là loại đó. Sai hoặc không nhìn ra thì bỏ, sai tên thì đổi. Ghi `<tạm>/soat.json`: `{"da_soat": tổng số mục, "bo": "3 7-9", "doi": {"tên đúng": "12"}}`.
   - `<tạm>/nham-*.png`, biển đã có mà máy gọi tên khác: ô xanh là `tên đang ghi → máy gọi?`. Ghi `<tạm>/soat-nham.json` cùng kiểu: `bo` là chắc chắn không phải biển đang ghi mà cũng không biết là biển gì, `doi` là tên đúng. Không nhắc tới nghĩa là tên đang ghi đúng. Nhìn không ra thì để nguyên.
   - Hay sai: "hết khu đông dân cư" (có gạch chéo đỏ) máy đọc thành "khu đông dân cư"; "hầm", "đi chậm" lẫn với giao đường sắt. Số trên biển tốc độ phải đọc rõ.
6. `quet_moi.py ghi <kho> <tạm> <maps>`, rồi gom ảnh máy đọc sai để dạy lại:
   - `hoc.py gom <kho> <tạm> [<tạm>/bao.tsv]` (khoảng một phút; `bao.tsv` là chữ `gnavigator-bao` nếu người dùng có gửi). Nhìn **từng** tờ `<tạm>/hoc-*.png`, ghi `<tạm>/hoc.json` cùng kiểu `soat.json`: không nhắc tới là tên đề nghị đúng. Ô viền xanh mà mắt không đọc ra thì `bo`. Hai mục cùng một tấm ảnh thì giữ một.
   - `hoc.py ghi <kho> <tạm>`: thêm nhãn, in thứ `kho ghi sai`. Có thì sửa kho bằng `hoc-xoa.txt`, `hoc-bien.csv`, `hoc-tocdo.csv` cùng lúc với bước dưới. Lệnh in `ĐỦ ĐỂ DẠY` thì để tới bước 14.

   Có gì thay đổi thì:
   - `python ../ban-do-giao-thong/scripts/them.py --xoa <tạm>/xoa.txt <kho>/ban-do-giao-thong/nguon` **trước**, rồi `them.py` cho `bien.csv`, `tocdo.csv`. Commit, đẩy `<kho>`, đợi Release `ban-do-…` mới (skill `ban-do-giao-thong`, mục "Dựng bản mới").
   - Làm bản gọn từ Release đó (`bo_link.py`), giải nén vào thư mục có tên là ngày của bản, rồi trong `<maps>`: `python3 tools/build.py <thư mục>`, `python3 tools/check.py <thư mục>` phải đạt hết, sửa số liệu trong README.

## Biển bị tháo

7. `tim_go.py nghi <kho> <tạm> <maps>` (vài phút tới nửa giờ, chạy nền): so mọi biển, camera app báo với những thứ quanh nó được thấy sau này, hỏi ảnh của những chỗ đáng nghi. Chỉ chỗ có chuyến chụp chưa từng xét mới đi tiếp.
8. `tim_go.py loc <kho> <tạm>`: bỏ các chỗ mà ảnh mới vẫn có dấu biển.
9. `tim_go.py to <kho> <tạm>`, nhìn **từng** tờ `<tạm>/go-*.png`. Mỗi mục: ảnh cũ khoanh đỏ biển, bên cạnh là hai ảnh mới nhất nhìn về phía đó. Ghi `<tạm>/go.json`: `{"da_soat": tổng số mục, "go": "3 7-9"}` (tờ và mục đếm từ 0; không có gì thì `"go": ""`). Ô có chữ lỗi đỏ thì chạy lại `to` rồi mới nhìn. Chỉ ghi vào "go" khi đủ cả ba:
   - nhận ra đúng chỗ cũ nhờ nhà, tường, cột, cây;
   - khoảng trống nơi biển từng đứng nằm trong ảnh, không bị xe, cây, mưa hay tối che;
   - biển, cả cột của nó, không còn.
10. `tim_go.py ghi <kho> <tạm> <maps>`.

Còn lại để nguyên, nhất là camera: camera treo cao, ảnh mới thường cắt mất phần trên hoặc chụp từ gầm cầu, trên cầu, nên hiếm khi chứng minh được. Lần đầu (31/12/2026) nhìn 292 mục chỉ có 5 biển chắc là đã tháo, không camera nào. "Không thấy trong ảnh" chưa phải là "đã tháo".

Biển ghi là đã tháo nằm ở `<maps>/soat/da-go.csv`: gói bỏ nó, kho đầy đủ vẫn giữ, sau đó thấy lại thì gói tự lấy lại.

## Chốt và đẩy

11. `chot.py <kho> <tạm> <maps> <roads.bin>`: kiểm tra đủ các phần, dựng gói, dời mốc, ghi `goi-app/bien-bao.gnav` và một dòng nhật ký `da-quet/nhat-ky.csv`. Lần nào không có gì mới cũng chạy, để nhật ký ghi là đã dò.
12. Commit, đẩy `<maps>` rồi `<kho>`. Máy của `<kho>` đưa `main` lên sau khi dựng xong; app chỉ đọc `main`, nên kiểm tra: `gh api repos/pichu124/traffic-sign-detector/contents/ban-do-giao-thong/goi-app/bien-bao.gnav --jq .size` khớp file vừa ghi. App (từ 0.8.7) tự tải trong vòng 12 giờ.
13. Lưu nhãn mới: `bo.py goi <kho> --ghi-chu "…"`, commit, đẩy `<kho>` (skill `bo-nhan-dang-bien-bao`, mục "Lưu lên repo riêng tư"). Phiên bản chỉ thêm nhãn không bắt đọc lại ảnh cũ.
14. Bước 6 in `ĐỦ ĐỂ DẠY` (từ 50 nhãn mới) thì giờ mới dạy, chạy đúng các lệnh nó in, lần lượt từng lệnh, chạy nền. `--khong-kem` chỉ thay khi bộ mới bằng hoặc hơn bộ cũ trên ảnh để riêng; bị giữ bộ cũ thì thôi, không hạ điều kiện, không dùng `--thay`. Có bộ được thay thì làm lại bước 13. Dạy sau khi gói đã lên, vì bộ mới bắt `doc` đọc lại hết ảnh cũ: việc đó để lần quét sau tự làm.
15. Báo người dùng thêm: bao nhiêu nhãn mới, có dạy lại không, độ đúng trước và sau. Và: đã dò bao nhiêu biển cũ, bao nhiêu chỗ đáng nghi, thêm gì, bỏ gì theo loại, chỗ nào không hỏi được. Có thay đổi thì gửi kèm file gói. Chỉ thấy được chỗ có người chụp ảnh mới, nói rõ điều đó.

## Sổ trong `<kho>/ban-do-giao-thong/da-quet/`

| File | Nhớ gì |
|---|---|
| `moc.json` | ngày cập nhật gần nhất, bản bộ nhận dạng đã đọc hết ảnh cũ |
| `vat.csv.gz` | từng vật đã xem và ngày thấy lần cuối; vật bị loại mà có ngày mới hơn thì đọc lại |
| `mat-bo.csv` | thứ mắt đã xem và bỏ: máy gọi lại đúng tên đó trên cùng ảnh thì không hiện lại |
| `cho-cu.csv.gz` | từng biển đã xét những chuyến chụp nào |
| `nhat-ky.csv` | mỗi lần chốt một dòng; `bien_moi` gồm cả biển đổi tên hoặc vừa được mắt xác nhận |

## Giới hạn tốc độ trong gói

Gói điền số cho đường chưa có (`gnavtools/tocdo.py`): chỉ quãng nằm giữa hai biển cùng số, cùng chiều, trên đường thường; một biển lẻ không dùng vì chỉ khớp khoảng 4/10. `chot.py` báo còn biển chưa xem ảnh thì:

    cd <gnavigator>/tools && python -m gnavtools.goi <maps>/app/maps.sqlite --out <tạm>/thu.gnav --duong <roads.bin> --can-soat <tạm>/can-soat.csv

Xem ảnh từng biển trong `can-soat.csv`, ghi vào `<maps>/soat/toc-do.csv` là `dùng` hoặc `bỏ` (biển phụ xe tải, giá treo theo làn, cổng, công trường, không đọc được), chạy lại tới khi còn 0. Danh sách gồm cả biển đã xem mà trái với số bản đồ. Biển rõ số, không biển phụ, đúng đường thì thêm đường đó vào `toc-do-de.csv` để lấy theo biển; không thì ghi biển là `bỏ`. Thứ tự tin: biển thật ở hai đầu quãng đường, rồi văn bản công bố, rồi số bản đồ, rồi mức theo luật.

## Gộp và gắn lại biển khi dựng gói

`goi.py` gộp các điểm cùng loại, cùng số, lệch chiều dưới 60 độ, cách nhau tới 40 m (một cột chụp từ nhiều chuyến xe); khác chiều mà cách dưới 25 m thì giữ để báo nhưng chỉ vẽ một. Biển dừng lại, nhường đường ghi theo đường lớn mà cạnh đó có ngõ nối vào thì đổi về chiều từ ngõ ra (`sidesigns.py`), không vẽ. Đừng làm vậy với biển cấm rẽ: đã xem ảnh, phần lớn gắn đúng đường. Kho vẫn giữ đủ mọi điểm. Cột `truoc_gop` trong nhật ký là số điểm trước khi gộp, `chot.py` dùng nó để phát hiện gói hụt.

## Nhớ

- Người dùng gửi chữ bắt đầu bằng `gnavigator-bao` là các chỗ họ bấm nút lá cờ trong app (0.8.8 trở lên, cột xem `ReportLog.kt`): xem ảnh quanh các chỗ đó trước khi nhìn tờ khác. Đó là vị trí thật của họ, chỉ để trong `<tạm>`.
- Gói, ảnh, dữ liệu quét không vào repo gnavigator hay APK (đều công khai). Các lệnh tự từ chối ghi vào đây.
- Thêm loại biển: thêm vào **cuối** `KINDS` trong `goi.py` và `SignKind` trong `SignPack.kt`.
- Sửa mã: viết test trước, chạy `python -m unittest discover -s tests` ở skill này và skill `ban-do-giao-thong`.
- Nhãn để dạy phải do mắt xem ảnh, không lấy thẳng tên máy đọc: máy tự dạy bằng lời của nó thì sai càng thêm chắc.
