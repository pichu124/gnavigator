"""Làm bản gọn của một bản đồ đã dựng: bỏ mọi link và mã ảnh Mapillary, giữ nguyên mọi điểm và mọi cột khác.

    python bo_link.py ban-do-giao-thong-<ngày>.<số>.zip thư-mục-ra

Ra file cùng tên thêm "-gon". Tự so với bản gốc, khác chỗ nào ngoài link là dừng. Chỉ để dùng riêng (xem SKILL.md).
"""
import json
import re
import shutil
import sqlite3
import sys
import tempfile
import zipfile
from pathlib import Path

import gop

TEN = "ban-do-giao-thong"
CON_SOT = re.compile(rb"mapillary|pkey=", re.I)


def tach_trang(h):
    """(phần trước, dữ liệu, phần sau) của trang bản đồ."""
    i = h.index('{"l":')
    d, n = json.JSONDecoder().raw_decode(h[i:])
    return h[:i], d, h[i + n:]


def gon_trang(h):
    truoc, d, sau = tach_trang(h)
    for p in d["p"]:
        p[9] = ""  # mã ảnh, xem `diem` trong xuat.py
    for g in d["g"]:
        g["i"] = ""
    d["t"] = [t.replace("cần mở ảnh xem", "cần kiểm tra lại") for t in d["t"]]
    dong = sau.split("\n")
    nut = [x for x in dong if "mapillary" in x]
    if len(nut) != 2 or not all(x.strip().startswith(("if(photo)", "else if(link)")) and x.endswith(";") for x in nut):
        sys.exit("Dừng: trang.html đã đổi, xem lại chỗ hai nút mở ảnh.")
    sau = "\n".join(x for x in dong if x not in nut).replace("Phải mở ảnh xem.", "Cần kiểm tra lại.")
    return truoc + json.dumps(d, ensure_ascii=False, separators=(",", ":")).replace("</", "<\\/") + sau


def gon_sqlite(goc, ra):
    shutil.copy(goc, ra)
    db = sqlite3.connect(ra)
    for t in ("diem", "camera"):
        db.execute(f"alter table {t} drop column xem_anh")
    db.commit()
    db.execute("vacuum")
    db.execute("attach ? as goc", (str(goc),))
    for (t,) in db.execute("select name from main.sqlite_master where type='table'").fetchall():
        cot = ", ".join(r[1] for r in db.execute(f"pragma main.table_info({t})"))
        a, b = (db.execute(f"select {cot} from {k}.{t} order by rowid") for k in ("goc", "main"))
        if any(x != y for x, y in zip(a, b)) or a.fetchone() or b.fetchone():
            sys.exit(f"Dừng: bảng {t} khác bản gốc.")
    db.close()


def _o(x):
    """Mọi ô của một trang tính, theo thứ tự: [(cột, dòng, phần còn lại)]."""
    return re.findall(r'<c r="([A-Z]+)(\d+)"([^>]*?/>|.*?</c>)', x)


def gon_xlsx(goc, ra):
    """Bỏ cột "Ảnh" thẳng trong XML để giữ nguyên định dạng. Cột "Ảnh" đứng cuối hoặc kế cuối."""
    with zipfile.ZipFile(goc) as z:
        f = {n: z.read(n).decode() for n in z.namelist()}
    chu = [re.sub("<[^>]+>", "", s) for s in re.findall(r"<si>(.*?)</si>", f["xl/sharedStrings.xml"], re.S)]
    ma = chu.index("Ảnh")
    for k in re.findall(r'<sheet name="[^"]+" sheetId="(\d+)"', f["xl/workbook.xml"]):
        ten, rel = f"xl/worksheets/sheet{k}.xml", f"xl/worksheets/_rels/sheet{k}.xml.rels"
        x = f[ten]
        m = re.search(rf'<c r="([A-Z])1"[^>]*t="s"><v>{ma}</v></c>', x)
        if not m:
            continue
        c, cu = m[1], _o(x)
        cuoi = re.search(r'<autoFilter ref="A1:([A-Z])', x)[1]
        if ord(cuoi) - ord(c) not in (0, 1):
            sys.exit(f"Dừng: cột Ảnh không ở cuối trang {k}.")
        moi, q = chr(ord(cuoi) - 1), ord(c) - 64
        bo = set(re.findall(rf'<hyperlink ref="{c}\d+" r:id="(rId\d+)"', x))
        x = re.sub(rf'<hyperlink ref="{c}\d+"[^>]*/>|<col min="{q}" max="{q}"[^>]*/>', "", x)
        x = re.sub(rf'<c r="{c}\d+"(?:[^>]*/>|.*?</c>)', "", x)
        if cuoi != c:
            x = re.sub(rf'(<(?:c r|hyperlink ref)="){cuoi}(\d+")', rf"\g<1>{c}\2", x)
            x = x.replace(f'<col min="{q + 1}" max="{q + 1}"', f'<col min="{q}" max="{q}"')
        x = x.replace("<hyperlinks></hyperlinks>", "")
        x = re.sub(rf'(<(?:autoFilter|dimension) ref="A1:){cuoi}', rf"\g<1>{moi}", x)
        x = re.sub(r' spans="[\d:]+"', "", x)
        if [(c if a == cuoi else a, *b) for a, *b in cu if a != c] != _o(x):
            sys.exit(f"Dừng: trang tính {k} khác bản gốc.")
        f[ten] = x
        f["xl/workbook.xml"] = re.sub(rf'(localSheetId="{int(k) - 1}" hidden="1">[^<]*!\$A\$1:\$){cuoi}', rf"\g<1>{moi}", f["xl/workbook.xml"])
        con = re.sub(r'<Relationship Id="(rId\d+)"[^>]*/>', lambda r: "" if r[1] in bo else r[0], f.pop(rel, ""))
        if "<Relationship " in con:
            f[rel] = con
    with zipfile.ZipFile(ra, "w", zipfile.ZIP_DEFLATED) as z:
        for n, d in f.items():
            z.writestr(n, d)


def con_sot(p):
    """Số chỗ còn nhắc Mapillary trong một file (mở cả file nén như .xlsx)."""
    if zipfile.is_zipfile(p):
        with zipfile.ZipFile(p) as z:
            return sum(len(CON_SOT.findall(z.read(n))) for n in z.namelist())
    return len(CON_SOT.findall(Path(p).read_bytes()))


def lam(goc, ra):
    goc, ra = Path(goc), gop.ngoai_app(ra)
    ra.mkdir(parents=True, exist_ok=True)
    dich = ra / f"{goc.stem}-gon.zip"
    with tempfile.TemporaryDirectory() as t:
        a, b = Path(t, "goc"), Path(t, "gon")
        b.mkdir()
        with zipfile.ZipFile(goc) as z:
            for duoi in ("html", "sqlite", "xlsx"):
                z.extract(f"{TEN}.{duoi}", a)
        (b / f"{TEN}.html").write_text(gon_trang((a / f"{TEN}.html").read_text(encoding="utf-8")), encoding="utf-8")
        gon_sqlite(a / f"{TEN}.sqlite", b / f"{TEN}.sqlite")
        gon_xlsx(a / f"{TEN}.xlsx", b / f"{TEN}.xlsx")
        for p in sorted(b.iterdir()):
            if con_sot(p):
                sys.exit(f"Dừng: {p.name} còn {con_sot(p)} chỗ nhắc Mapillary.")
        with zipfile.ZipFile(dich, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
            for p in sorted(b.iterdir()):
                z.write(p, p.name)
    print("Không còn link Mapillary, mọi điểm và cột khác y như bản gốc:", dich)
    return dich


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    lam(*sys.argv[1:])
