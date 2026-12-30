"""Dữ liệu để định vị các chỗ phạt tốc độ trong data/enforcement: cột km, hình các đường được nêu tên, ranh giới xã.

Chỉ để đo; app không dùng trực tiếp. Cách dùng: spots.py <north.osm.pbf>. Kết quả in ra nhật ký, phần hình nén bằng zlib + base64.
"""

import base64
import json
import re
import sys
import zlib

import osmium
import shapely
from shapely import wkb
from shapely.geometry import LineString, Point
from shapely.strtree import STRtree

from gnavtools import osmload

BOX = (105.75, 20.40, 107.0, 21.75)
NUMBERS = "17|18|31|37|1|1A|38|285|286|287|292|293|295|295B|296|298"
REF = re.compile(rf"^(QL|ĐT|TL|DT|HL|CT)?\.? ?({NUMBERS})$")
NAME = re.compile(rf"(QL|Quốc lộ|Tỉnh lộ|TL|ĐT|DT|Đường tỉnh)\.? ?({NUMBERS})\b|Đường nối cao tốc Hà Nội|Trần Hưng Đạo")
SPECIAL = re.compile(r"Nhật Tân|cao tốc Cầu Giẽ")
COMMUNES = ["Song Liễu", "Đại Đồng", "Yên Thế", "Tiên Du", "Tân Dĩnh", "Lạng Giang", "Chũ", "Phượng Sơn", "Tam Đa", "Tân Yên",
            "Mão Điền", "Đồng Nguyên", "Võ Cường", "Yên Định", "Tiên Lục", "Hợp Thịnh", "Lục Nam", "Nghĩa Phương", "Phương Liễu",
            "Quế Võ", "Trung Chính", "Đông Cứu", "Tự Lạn", "Nam Xang", "Kim Thanh"]
FAC = osmium.geom.WKBFactory()


class Bounds(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.found = []

    def area(self, a):
        t = a.tags
        if t.get("boundary") != "administrative" or t.get("admin_level") not in ("6", "7", "8", "9"):
            return
        name = t.get("name", "")
        if any(name.endswith(c) for c in COMMUNES):
            try:
                g = wkb.loads(FAC.create_multipolygon(a), hex=True)
            except RuntimeError as e:
                print("ranh giới hỏng", name, e)
                return
            if g.intersects(shapely.box(*BOX)):
                self.found.append((name, t.get("admin_level"), g))


def main() -> None:
    path = sys.argv[1]
    data = osmload.load(path)
    roads = []
    for w in data.ways:
        name, ref = w.tags.get("name", ""), w.tags.get("ref", "")
        if SPECIAL.search(name):
            keep = {k: v for k, v in w.tags.items() if k.startswith(("name", "highway", "maxspeed", "motor", "oneway", "lanes", "access", "source"))}
            print("DUONG", w.id, w.coords[0], w.coords[-1], json.dumps(keep, ensure_ascii=False))
        if any(REF.match(r.strip()) for r in ref.split(";")) or NAME.search(name):
            if BOX[0] < w.coords[0][0] < BOX[2] and BOX[1] < w.coords[0][1] < BOX[3]:
                roads.append(w)
    lines = [LineString(w.coords) for w in roads]
    tree = STRtree(lines)
    print(len(roads), "đoạn đường được nêu tên")

    for o in osmium.FileProcessor(path, osmium.osm.NODE).with_filter(osmium.filter.KeyFilter("highway", "distance", "pk", "milestone", "marker")):
        t = o.tags
        if t.get("highway") == "milestone" or "pk" in t or "milestone" in t or t.get("marker") == "milestone" or ("distance" in t and "railway" not in t):
            p = Point(o.location.lon, o.location.lat)
            near = tree.query(p.buffer(0.0004))
            names = sorted({roads[i].tags.get("ref", "") + "/" + roads[i].tags.get("name", "") for i in near})
            print("COT", o.location.lat, o.location.lon, json.dumps(dict(t), ensure_ascii=False), names)

    b = Bounds()
    b.apply_file(path, locations=True)
    for name, level, g in b.found:
        inside: dict[str, list] = {}
        for i in tree.query(g, predicate="intersects"):
            part = lines[i].intersection(g)
            if part.length > 0:
                inside.setdefault(roads[i].tags.get("ref", "") + "/" + roads[i].tags.get("name", ""), []).append(part)
        for road, parts in sorted(inside.items()):
            u = shapely.unary_union(parts)
            print("XA", name, level, "|", road, "|", [round(v, 5) for v in u.bounds], round(u.length * 107, 2), "km")
        print("XA", name, level, "khung", [round(v, 4) for v in g.bounds])

    blob = json.dumps({
        "roads": [[w.id, w.tags.get("ref", ""), w.tags.get("name", ""), w.tags["highway"], w.tags.get("oneway", ""), w.node_ids[0], w.node_ids[-1],
                   [[round(x, 5), round(y, 5)] for x, y in w.coords]] for w in roads],
        "communes": [[n, l, [round(v, 5) for v in g.bounds], g.simplify(0.0003).wkt] for n, l, g in b.found],
    }, ensure_ascii=False).encode()
    text = base64.b64encode(zlib.compress(blob, 9)).decode()
    for i in range(0, len(text), 4000):
        print("HINH", text[i:i + 4000])


main()
