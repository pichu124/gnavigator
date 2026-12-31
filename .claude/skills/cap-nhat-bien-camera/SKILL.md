---
name: cap-nhat-bien-camera
description: Use when quét, cập nhật, làm mới biển báo hoặc camera cho app gnavigator; khi tới hẹn quét hằng tháng; khi hỏi biển hay camera mới gắn, đã tháo; khi dựng, đẩy gói bien-bao.gnav; khi sửa quet_moi.py, tim_go.py, chot.py hay các file trong soat/.
---

# Cập nhật biển báo, camera cho app

**Quy định: mỗi lần cập nhật phải dò hết cả hai phần, trong cùng một lần quét.**

- **Mới:** mọi ô có điểm đều hỏi lại Mapillary, thứ chưa từng xem thì đọc và soát.
- **Cũ:** mọi biển, camera app đang báo đều xét lại xem còn đó không, không giới hạn theo ngày hay khu vực.

`scripts/chot.py` là cửa duy nhất đưa gói lên: thiếu phần nào nó in ra bước cần làm và không ghi gói. Bị từ chối thì làm nốt bước đó. Không tự chép gói vào `goi-app/`, không sửa sổ hay nới ngưỡng trong lệnh để qua cửa. Không kịp làm hết thì giữ `<tạm>` để làm tiếp trong 7 ngày, để app dùng gói cũ, báo người dùng còn thiếu bước nào. "Phần cũ để tháng sau" cũng là chưa đủ.

`<kho>` = clone `pichu124/traffic-sign-detector`, `<maps>` = clone `pichu124/maps-collector`, `<tạm>` = thư mục mới ngoài mọi repo, dùng suốt một lần. Mọi lệnh dưới đây là `<tạm>/venv/bin/python scripts/<lệnh>`, chạy từ thư mục skill này. Làm hết không cần hỏi người dùng, trừ khi lệnh dừng.

## Chuẩn bị

1. Lấy bản mới nhất của ba repo; `gh api repos/<repo> --jq .private` của hai repo dữ liệu phải là `true`.
2. `python3 -m venv <tạm>/venv && <tạm>/venv/bin/pip install torch opencv-python-headless pillow requests xlsxwriter osmium`.
3. `curl -L -o <tạm>/roads.bin https://github.com/pichu124/gnavigator/releases/download/dev/roads.bin`.

Lệnh nào bị ngắt hay báo còn chỗ hỏng thì chạy lại đúng lệnh đó, nó làm tiếp phần còn lại. Mapillary có thể trả lỗi mãi ở vài chục chỗ quá nhiều ảnh; `chot.py` cho phép tới 2%.

## Phần mới

4. `quet_moi.py quet <kho> <tạm> <maps>` (khoảng 20 phút, chạy nền), rồi `doc <kho> <tạm>`, `to <kho> <tạm>`.
5. Nhìn từng tờ `<tạm>/to-*.png`: ô xanh là tên loại, các ô sau là biển máy cho là loại đó, số ở dưới ảnh. Sai hoặc không nhìn ra thì bỏ, sai tên thì đổi. Ghi `<tạm>/soat.json`: `{"da_soat": tổng số mục, "bo": "3 7-9", "doi": {"tên đúng": "12"}}`.
   - Hay sai: "hết khu đông dân cư" (có gạch chéo đỏ) máy đọc thành "khu đông dân cư"; "hầm", "đi chậm" lẫn với giao đường sắt. Số trên biển tốc độ phải đọc rõ. Ảnh nhỏ thì mở `<tạm>/anh/<mã>.jpg`, mã ở `danh-sach.json`.
6. `quet_moi.py ghi <kho> <tạm> <maps>`. Có biển mới thì:
   - `python ../ban-do-giao-thong/scripts/them.py` cho `bien.csv`, `tocdo.csv`, commit, đẩy `<kho>`, đợi Release `ban-do-…` mới (skill `ban-do-giao-thong`, mục "Dựng bản mới").
   - Làm bản gọn từ Release đó (`bo_link.py`), giải nén vào thư mục có tên là ngày của bản, rồi trong `<maps>`: `python3 tools/build.py <thư mục>`, `python3 tools/check.py <thư mục>` phải đạt hết, sửa số liệu trong README.

## Phần cũ

7. `tim_go.py nghi <kho> <tạm> <maps>` (vài phút tới nửa giờ, chạy nền): xét mọi biển, camera app báo, hỏi ảnh mới của những chỗ đáng nghi.
8. `tim_go.py loc <kho> <tạm>`: bỏ các chỗ mà ảnh mới vẫn có dấu biển.
9. `tim_go.py to <kho> <tạm>`, nhìn **từng** tờ `<tạm>/go-*.png`. Mỗi mục: ảnh cũ khoanh đỏ biển, bên cạnh là hai ảnh mới nhất nhìn về phía đó. Ghi `<tạm>/go.json`: `{"da_soat": tổng số mục, "go": "3 7-9"}` (tờ và mục đếm từ 0; không có gì thì `"go": ""`). Ô có chữ lỗi đỏ thì chạy lại `to` rồi mới nhìn. Chỉ ghi vào "go" khi đủ cả ba:
   - nhận ra đúng chỗ cũ nhờ nhà, tường, cột, cây;
   - khoảng trống nơi biển từng đứng nằm trong ảnh, không bị xe, cây, mưa hay tối che;
   - biển, cả cột của nó, không còn.
10. `tim_go.py ghi <kho> <tạm> <maps>`.

Còn lại để nguyên, nhất là camera: camera treo cao, ảnh mới thường cắt mất phần trên hoặc chụp từ gầm cầu, trên cầu, nên hiếm khi chứng minh được. Lần đầu (31/12/2026) nhìn 292 mục chỉ có 5 biển chắc là đã tháo, không camera nào. "Không thấy trong ảnh" chưa phải là "đã tháo".

Sổ `da-quet/cho-cu.csv.gz` nhớ từng chỗ đã nhìn tới ảnh ngày nào, tháng sau chỉ hiện lại chỗ có ảnh mới hơn. Biển ghi là đã tháo nằm ở `<maps>/soat/da-go.csv`: gói bỏ nó, kho đầy đủ vẫn giữ, sau đó thấy lại thì gói tự lấy lại.

## Chốt và đẩy

11. `chot.py <kho> <tạm> <maps> <roads.bin>`: kiểm tra đủ hai phần, dựng gói, ghi `goi-app/bien-bao.gnav` và một dòng nhật ký `da-quet/nhat-ky.csv`. Tháng không có gì mới cũng chạy, để nhật ký ghi là đã dò.
12. Commit, đẩy `<maps>` rồi `<kho>`. Máy của `<kho>` đưa `main` lên sau khi dựng xong; app chỉ đọc `main`, nên kiểm tra: `gh api repos/pichu124/traffic-sign-detector/contents/ban-do-giao-thong/goi-app/bien-bao.gnav --jq .size` khớp file vừa ghi. App (từ 0.8.7) tự tải trong vòng 12 giờ.
13. Báo người dùng: đã dò bao nhiêu biển cũ, bao nhiêu chỗ đáng nghi, thêm gì, bỏ gì theo loại, chỗ nào không hỏi được. Có thay đổi thì gửi kèm file gói. Chỉ thấy được chỗ có người chụp ảnh mới, nói rõ điều đó.

## Giới hạn tốc độ trong gói

Gói điền số cho đường chưa có (`gnavtools/tocdo.py`): chỉ quãng nằm giữa hai biển cùng số, cùng chiều, trên đường thường; một biển lẻ không dùng vì chỉ khớp khoảng 4/10. `chot.py` báo còn biển chưa xem ảnh thì:

    cd <gnavigator>/tools && python -m gnavtools.goi <maps>/app/maps.sqlite --out <tạm>/thu.gnav --duong <roads.bin> --can-soat <tạm>/can-soat.csv

Xem ảnh từng biển trong `can-soat.csv`, ghi vào `<maps>/soat/toc-do.csv` là `dùng` hoặc `bỏ` (biển phụ xe tải, giá treo theo làn, cổng, công trường, không đọc được), chạy lại tới khi còn 0. `toc-do-de.csv` là các đường lấy số theo biển thay số bản đồ: chỉ thêm khi chắc bản đồ sai.

## Nhớ

- Gói, ảnh, dữ liệu quét không vào repo gnavigator hay APK (đều công khai). Các lệnh tự từ chối ghi vào đây.
- Thêm loại biển: thêm vào **cuối** `KINDS` trong `goi.py` và `SignKind` trong `SignPack.kt`.
- Sửa mã: viết test trước, chạy `python -m unittest discover -s tests` ở skill này và skill `ban-do-giao-thong`.
- Đổi tên máy đọc sai ở bước 5 không tự dạy lại bộ nhận dạng; có dạy lại thì theo skill `bo-nhan-dang-bien-bao`.
