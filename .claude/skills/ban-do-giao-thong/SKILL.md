---
name: ban-do-giao-thong
description: Use when trộn hai kho dữ liệu biển báo, camera, đường (kho quét ảnh và kho bản đồ) thành một kho, dựng lại, sửa, thêm điểm quét mới hay gửi kho "Bản đồ giao thông miền Bắc", làm bản gọn bỏ link Mapillary, hoặc khi cần làm một kho trộn tương tự.
---

# Bản đồ giao thông miền Bắc

Skill này giữ cách làm và mã trộn. **Repo riêng tư `pichu124/traffic-sign-detector` chỉ giữ dữ liệu và kết quả:** điểm quét từ ảnh ở `ban-do-giao-thong/nguon/`, mỗi bản đã trộn ở Releases, tên `ban-do-<ngày>.<số>`. Chưa có repo đó trong phiên thì `add_repo` với quyền push rồi clone.

## Yêu cầu của người dùng

Giữ nguyên trong mọi bản, chỉ đổi khi người dùng nói:

1. **Là một kho mới, không liên quan đến hai kho cũ.** Tên "Bản đồ giao thông miền Bắc", thư mục, tên file và số phiên bản riêng. Tên file không có chữ mapillary, osm. Hai kho cũ (kho quét ảnh Mapillary và kho A dựng từ OpenStreetMap, danh sách công an) không bị sửa.
2. **Bỏ nguồn.** Không cột, không thẻ, không ghi chú nào nêu tên nguồn của điểm. Nút "Mở ảnh" và "Sửa bản đồ" vẫn giữ trong bản đầy đủ vì cần để xem lại điểm; muốn không còn link Mapillary thì làm thêm bản gọn (mục "Bản gọn").
3. **Giữ cột "độ chắc"** cho từng điểm: trong bảng tính, file dữ liệu và thẻ trên bản đồ, camera cũng có.
4. **Dùng để thử nội bộ.** Trước khi đẩy, `gh api repos/pichu124/traffic-sign-detector --jq .private` phải là `true`. Sau này muốn đưa cho người khác thì phải ghi công lại: © những người đóng góp OpenStreetMap (ODbL), vn-road-data (ODbL), Mapillary (CC BY-SA 4.0).
5. **Là bộ bản đồ hoàn chỉnh:** đường và giới hạn tốc độ, biển, camera, đèn, vạch, có trang bản đồ mở bằng trình duyệt.
6. **Mã và skill ở repo này, repo riêng tư chỉ chứa dữ liệu và kết quả.** Ngược lại, không chép `nguon/` hay kết quả sang đây: repo này công khai.

## Cách trộn

| Thứ | Quy tắc (`scripts/gop.py`) |
|---|---|
| Biển | cùng loại, cùng số, cách tối đa 40 m là một; mỗi biển chỉ ghép một lần, cặp gần nhất trước |
| Đèn | các cột cách tối đa 40 m là một ngã tư |
| Camera | chỗ đã công bố là gốc, camera thấy trong ảnh cách tối đa 60 m gắn vào gốc; số còn lại cách nhau tối đa 50 m là một chỗ |
| Đường | giữ số của bản đồ, chưa có thì để trống |

**Không lấy biển trong ảnh để điền số cho đường.** Đã đo trên đường có sẵn số: chỉ khớp khoảng 3/10, vì biển hay thuộc một làn, nhánh ra hoặc đường song song. Chỗ khác nhau đưa vào "Đường cần xem".

Độ chắc: `do_chac` và `do_chac_camera` trong `scripts/xuat.py`. "hai nơi cùng ghi" là chắc nhất.

Điểm mới có thể không thành dòng mới mà ghép vào chỗ đã có. Biển tốc độ lấy tên của con đường gần và đúng hướng nhất, có thể khác tên ghi lúc quét. Báo người dùng khi gặp, kẻo tưởng mất điểm.

## Dựng bản mới

`<kho>` là bản clone của repo riêng tư.

| Khi | Làm |
|---|---|
| Quét ảnh thêm (mục "Quét hằng tháng"), sửa điểm | `python scripts/them.py quet-moi.csv <kho>/ban-do-giao-thong/nguon`: giữ dòng cũ, trùng `ma` thì thay. Đừng tự ghi đè file trong `nguon/`. Rồi commit, đẩy **repo riêng tư**: máy tự dựng |
| Sửa cách trộn, trang bản đồ | viết test trong `tests/` trước, chạy `python -m unittest discover -s tests` trong thư mục skill, commit, đẩy **repo này**, rồi ra lệnh dựng |
| Chỉ cần đường, camera công bố mới nhất | ra lệnh dựng |

Ra lệnh dựng: `gh api -X POST repos/pichu124/traffic-sign-detector/actions/workflows/ban-do.yml/dispatches -f ref=main`. Máy GitHub lấy mã trộn từ nhánh mặc định của repo này, dựng khoảng 10 phút, cất vào Releases. Đẩy từ nhánh khác thì dựng xong nó tự đưa `main` lên theo. Người dùng bảo "xem thử" cũng làm vậy: mỗi lần là một bản riêng, bản cũ vẫn còn.

Dựng thử trên máy mình (khoảng 30 giây, cần `pip install xlsxwriter`):

    python scripts/xuat.py --kho kho.sqlite --duong roads.bin --thi-tran <repo này>/data/towns.csv --nguon <kho>/ban-do-giao-thong/nguon --ra <scratchpad>/ra

`kho.sqlite` và `roads.bin` do `gnavtools` dựng, lệnh ở `.github/workflows/ban-do.yml` của repo riêng tư. `nguon` hoặc thư mục ra nằm trong repo này thì lệnh dừng.

## Quét hằng tháng

Tìm biển, camera **mới có** và **đã bị tháo** trong ảnh mới trên Mapillary rồi dựng gói mới cho app. Người dùng đặt hẹn từ 31/12/2026: máy tìm và đọc, **biển nào app sẽ báo thì phải nhìn bằng mắt** rồi mới ghi. Làm hết không cần hỏi, trừ khi lệnh dừng.

1. Lấy bản mới nhất của ba repo: repo này, `pichu124/traffic-sign-detector` (`<kho>`), `pichu124/maps-collector` (`<maps>`). Hai repo sau phải là riêng tư.
2. Trong thư mục tạm: `python3 -m venv venv && venv/bin/pip install torch opencv-python-headless pillow requests xlsxwriter`.
3. `venv/bin/python scripts/quet_moi.py quet <kho> <tạm> <maps>` (khoảng 20 phút, chạy nền), rồi `doc`, `to`. Máy tự bỏ những thứ đã xem ở `<kho>/ban-do-giao-thong/da-quet/`. Bị ngắt thì chạy lại đúng lệnh đó.
4. Nhìn từng tờ `<tạm>/to-*.png`: ô xanh là tên loại, các ô sau nó là biển máy cho là loại đó, số ghi dưới ảnh. Mục sai hoặc không nhìn ra thì bỏ, sai tên thì đổi. Hay gặp: "hết khu đông dân cư" (có gạch chéo đỏ) máy đọc thành "khu đông dân cư"; "hầm", "đi chậm" lẫn với giao đường sắt; số trên biển tốc độ phải đọc rõ. Ảnh nhỏ thì mở `<tạm>/anh/<mã>.jpg`, mã ở `danh-sach.json`. Ghi `<tạm>/soat.json`.
5. `quet_moi.py ghi <kho> <tạm> <maps>`, rồi `them.py` cho `bien.csv` và `tocdo.csv`. Không có biển mới thì chỉ commit sổ `da-quet`, bỏ bước 7 và 8.
6. Tìm biển, camera đã tháo, cùng thư mục tạm (cần thêm `pip install osmium`): `scripts/tim_go.py nghi <kho> <tạm> <maps> <ngày lần quét trước>` (chạy nền), rồi `to`. Mỗi mục là ảnh cũ thấy biển, bên cạnh là các ảnh mới nhìn về đúng chỗ đó. Chỉ ghi "go" vào `<tạm>/go.json` khi ảnh mới nhìn rõ đúng chỗ cũ (đối chiếu cột, nhà, cây) mà biển không còn; bị che, tối, không nhận ra chỗ thì để nguyên. `tim_go.py ghi` thêm vào `<maps>/soat/da-go.csv`, gói bỏ các chỗ đó. Thấy lại biển sau ngày ghi thì gói tự lấy lại. Kho đầy đủ không bị xoá dòng nào.
7. Có biển mới thì đẩy repo riêng tư, đợi Release `ban-do-…` mới, có dòng "Đếm lại, không rơi điểm nào".
8. Cập nhật maps-collector: làm bản gọn (mục dưới), giải nén vào thư mục tên là ngày của bản đó, `python3 tools/build.py <thư mục>`, `python3 tools/check.py <thư mục>` phải đạt hết, sửa số liệu trong README, commit.
9. Dựng gói theo mục "Gói cho app". So với số biển ở lần trước: ít đi nhiều hơn số vừa gỡ thì tìm hiểu trước khi gửi. Đẩy gói lên `<kho>` để app tự tải, và gửi người dùng một bản kèm số biển mới, số biển bỏ theo loại. Không thêm, không bỏ gì thì báo một câu, không cần gửi gói.
10. Sửa tên máy đọc sai ở bước 4 không tự động dạy lại bộ nhận dạng. Nếu có dạy lại thì theo skill `bo-nhan-dang-bien-bao`.

## Bản gọn, không link Mapillary

Khi người dùng bảo "bỏ link Mapillary", "bản không có nguồn ảnh", "bản gọn": làm từ zip đã có ở Releases, không cần dựng lại, không sửa bản đầy đủ.

    gh api -H "Accept: application/octet-stream" $(gh api repos/pichu124/traffic-sign-detector/releases/tags/<ban-do-…> --jq '.assets[0].url') > <scratchpad>/ban-do-giao-thong-<ngày>.<số>.zip
    python scripts/bo_link.py <scratchpad>/ban-do-giao-thong-<ngày>.<số>.zip <scratchpad>/gon

- Bỏ: cột "Ảnh", cột `xem_anh`, mã ảnh và nút "Mở ảnh", "Xem ảnh quanh đây". Giữ: mọi điểm, vị trí, độ chắc, nút "Sửa bản đồ". Lệnh tự so với bản gốc và dừng nếu khác hoặc còn sót.
- Mở trang bản đồ, chạm một biển, một camera, rồi gửi người dùng file `-gon.zip`.
- Nói rõ: bản gọn không kiểm tra lại được bằng ảnh, nên giữ cả bản đầy đủ. Bỏ link không đổi nguồn: bản này chỉ để dùng riêng; đưa cho người khác thì phải ghi công như yêu cầu 4.
- Sửa nút mở ảnh hay cột trong `trang.html`, `xuat.py` thì sửa `bo_link.py` theo.

## Gói cho app

Người dùng đã cho dùng kho này trong app (31/12/2026). Kho dạng app đọc được nằm ở repo riêng tư `pichu124/maps-collector`. App (từ 0.8.7) tự tải gói từ nhánh `main` của `<kho>`, file `ban-do-giao-thong/goi-app/bien-bao.gnav`, bằng mã chỉ đọc người dùng dán một lần. Có bản mới thì dựng gói, chép vào đó, commit, đẩy `<kho>`: máy dựng xong tự đưa `main` lên. Kiểm tra lại: `gh api repos/pichu124/traffic-sign-detector/contents/ban-do-giao-thong/goi-app/bien-bao.gnav --jq .size`. Gói ít hơn 80% số biển đang dùng thì app không tự thay.

    curl -L -o <scratchpad>/roads.bin https://github.com/pichu124/gnavigator/releases/download/dev/roads.bin
    cd tools && python -m gnavtools.goi <maps-collector>/app/maps.sqlite --out <scratchpad>/bien-bao.gnav --duong <scratchpad>/roads.bin --can-soat <scratchpad>/can-soat.csv

`--duong` điền giới hạn tốc độ cho đường chưa có số (`tocdo.py`): chỉ quãng nằm giữa hai biển cùng số, cùng chiều, trên đường thường. Một biển lẻ không dùng, vì chỉ khớp khoảng 4/10. Các file do mắt người soát, ở `<maps-collector>/soat/`:

- `toc-do.csv`: biển tốc độ đã xem ảnh. Lệnh in ra biển cần xem ở `can-soat.csv`; xem xong ghi `dùng` hoặc `bỏ` (biển phụ xe tải, giá treo theo làn, cổng, công trường, không đọc được) rồi chạy lại tới khi còn 0.
- `toc-do-de.csv`: các đường mà số trên biển thay số của bản đồ. Chỉ thêm khi đã chắc bản đồ sai.
- `da-go.csv`: biển, camera đã tháo (mục "Quét hằng tháng").

Gói không vào repo này hay APK (đều công khai); lệnh tự từ chối ghi vào đây. Thêm loại biển: thêm vào cuối `KINDS` trong `goi.py` và `SignKind` trong `SignPack.kt`.

## Trước khi báo xong

- Dòng "Đếm lại, không rơi điểm nào" có trong bước "Trộn" của lần dựng. `xuat.py` tự đếm và dừng nếu rơi điểm.
- Tải file zip từ Releases về, giải nén được, đủ ba file.
- Trong `.sqlite`: không điểm nào trống `do_chac`; `ghi_chu` không có chữ osm, mapillary.
- Mở trang bản đồ ở cỡ điện thoại và máy tính, chạm một biển, một camera, một con đường, không có lỗi.
- Gửi người dùng file zip (SendUserFile), kèm vài con số chính.
