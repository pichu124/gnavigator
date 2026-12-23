"""Khảo sát dữ liệu OSM miền Bắc theo tỉnh: giới hạn tốc độ, biển báo, camera, và dung lượng khi đóng gói.

Chỉ để đo; app không dùng kết quả này. Cách dùng: north.py <north.osm.pbf>
"""

import json
import re
import sys
import time
import zlib
from collections import Counter, defaultdict

import osmium
import shapely
from shapely import wkb
from shapely.strtree import STRtree

from gnavtools import osmload, roadsdb
from gnavtools.geo import line_length_m

# Các tỉnh, thành miền Bắc sau sắp xếp 2025.
NORTH = ["Hà Nội", "Hải Phòng", "Quảng Ninh", "Bắc Ninh", "Hưng Yên", "Ninh Bình", "Phú Thọ", "Thái Nguyên",
         "Lào Cai", "Tuyên Quang", "Lạng Sơn", "Cao Bằng", "Sơn La", "Điện Biên", "Lai Châu"]
GROUPS = {"motorway": "cao tốc", "trunk": "quốc lộ", "primary": "đường lớn", "secondary": "đường vừa", "tertiary": "đường vừa"}
FAC = osmium.geom.WKBFactory()


class Areas(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.provinces, self.levels, self.built = [], Counter(), []

    def area(self, a):
        t = a.tags
        if t.get("boundary") == "administrative":
            self.levels[t.get("admin_level", "?")] += 1
            if t.get("admin_level") == "4":
                try:
                    self.provinces.append((t.get("name", "?"), wkb.loads(FAC.create_multipolygon(a), hex=True)))
                except RuntimeError as e:
                    print("ranh giới hỏng", t.get("name"), e)
        elif t.get("landuse") == "residential":
            try:
                self.built.append(wkb.loads(FAC.create_multipolygon(a), hex=True))
            except RuntimeError:
                pass


class Things(osmium.SimpleHandler):
    """Mọi thứ là biển báo, đèn, camera; cả điểm lẫn thẻ trên đường."""

    def __init__(self):
        super().__init__()
        self.points, self.signs, self.enforce = [], Counter(), Counter()

    def node(self, n):
        t = n.tags
        if len(t) == 0:
            return
        kinds = []
        if "traffic_sign" in t:
            kinds.append("biển báo (điểm)")
            self.signs[t["traffic_sign"][:40]] += 1
        h = t.get("highway")
        if h == "speed_camera":
            kinds.append("camera tốc độ")
        if h == "traffic_signals":
            kinds.append("đèn giao thông")
        if h in ("stop", "give_way"):
            kinds.append("dừng/nhường")
        if t.get("man_made") == "surveillance" and (t.get("surveillance") == "traffic" or "traffic" in t.get("surveillance:zone", "") or t.get("surveillance:type") == "ALPR"):
            kinds.append("camera giao thông")
        if "maxheight" in t or "maxweight" in t:
            kinds.append("hạn chế cao/nặng (điểm)")
        if kinds:
            self.points.append((n.location.lon, n.location.lat, kinds))

    def relation(self, r):
        if r.tags.get("type") == "enforcement":
            self.enforce[r.tags.get("enforcement", "?")] += 1


def step(name, t0=[time.time()]):
    print(f"[{time.time() - t0[0]:.0f}s] {name}", flush=True)
    t0[0] = time.time()


def main(path):
    ar = Areas()
    ar.apply_file(path)
    step(f"ranh giới: {[(n, round(g.area, 2)) for n, g in ar.provinces]}; cấp {dict(ar.levels)}; khu dân cư {len(ar.built)}")
    polys = [(n, g) for n, g in ar.provinces if any(k in n for k in NORTH)]
    tree, built = STRtree([g for _, g in polys]), STRtree(ar.built)

    def provinces_of(xy):
        out = ["(ngoài miền Bắc)"] * len(xy)
        if not xy:
            return out
        q = tree.query(shapely.points(xy), predicate="intersects")
        for i, j in zip(*q):
            out[i] = polys[j][0]
        return out

    th = Things()
    th.apply_file(path)
    counts = defaultdict(Counter)
    for p, (_, _, kinds) in zip(provinces_of([(x, y) for x, y, _ in th.points]), th.points):
        for k in kinds:
            counts[p][k] += 1
    step("điểm")
    print("BIỂN", json.dumps(th.signs.most_common(60), ensure_ascii=False))
    print("ENFORCEMENT", dict(th.enforce))

    data = osmload.load(path)
    step(f"{len(data.ways)} đường, {len(data.restrictions)} cấm rẽ, {len(data.pois)} địa điểm")
    mids = [w.coords[len(w.coords) // 2] for w in data.ways]
    prov = provinces_of(mids)
    in_built = set(built.query(shapely.points(mids), predicate="intersects")[0].tolist())
    km, tag_km, tag_n = defaultdict(Counter), Counter(), Counter()
    ways_in = Counter()
    for i, (w, p) in enumerate(zip(data.ways, prov)):
        ways_in[p] += 1
        d = line_length_m(w.coords) / 1000
        t = w.tags
        g = GROUPS.get(w.highway.removesuffix("_link"), "đường nhỏ")
        has = any(re.match(r"\d", t.get(k, "")) for k in ("maxspeed", "maxspeed:forward", "maxspeed:backward", "maxspeed:motorcar"))
        km[p][g] += d
        km[p][g + "|số"] += d if has else 0
        km[p][g + "|dân cư"] += d if not has and i in in_built else 0
        if p.startswith("("):
            continue
        for k, v in t.items():
            if k.startswith(("maxspeed", "overtaking", "maxweight", "maxheight", "maxwidth", "maxaxleload", "hgv", "motorcycle", "motorcar", "zone:", "source:maxspeed", "minspeed", "traffic_sign", "access:conditional", "motor_vehicle", "turn:lanes")):
                name = k if k != "overtaking" else f"overtaking={v}"
                tag_km[name] += d
                tag_n[name] += 1
    node_xy = {}
    want = {r.via_node for r in data.restrictions}
    for w in data.ways:
        for nid, c in zip(w.node_ids, w.coords):
            if nid in want:
                node_xy[nid] = c
    rs = [node_xy[r.via_node] for r in data.restrictions if r.via_node in node_xy]
    for p in provinces_of(rs):
        counts[p]["cấm rẽ"] += 1
    order = ["cao tốc", "quốc lộ", "đường lớn", "đường vừa", "đường nhỏ"]
    total = Counter()
    for p in sorted(km, key=lambda p: -sum(km[p][g] for g in order)):
        if not p.startswith("("):
            total.update(km[p])
        print("TỈNH", p, "|", ways_in[p], "|", "; ".join(f"{g} {km[p][g]:.0f} km, số {100 * km[p][g + '|số'] / km[p][g]:.0f}%, còn lại trong dân cư {100 * km[p][g + '|dân cư'] / km[p][g]:.0f}%" for g in order if km[p][g] > 0), "|", dict(counts[p]))
    print("TỔNG", "; ".join(f"{g} {total[g]:.0f} km, số {100 * total[g + '|số'] / total[g]:.0f}%, dân cư {100 * total[g + '|dân cư'] / total[g]:.0f}%" for g in order if total[g] > 0))
    missing = [n for n in NORTH if not any(n in p for p, _ in polys)]
    print("THIẾU TỈNH", missing)
    print("TỔNG ĐIỂM", dict(sum((c for p, c in counts.items() if not p.startswith("(")), Counter())))
    print("THẺ", json.dumps([(k, tag_n[k], round(v)) for k, v in tag_km.most_common(45)], ensure_ascii=False))
    step("thống kê")

    # Dung lượng: đóng gói đúng như app đang dùng, chỉ các đường thuộc tỉnh miền Bắc.
    data.ways = [w for w, p in zip(data.ways, prov) if not p.startswith("(")]
    areas = osmload.load_areas(path)
    urban = (105.74, 20.95, 105.92, 21.10)

    def size(name, d, ar_):
        b = roadsdb.build(d, urban, [], "", ar_)
        print(f"CỠ {name}: {len(d.ways)} đường, {sum(len(w.coords) for w in d.ways)} điểm, {len(b) / 1e6:.1f} MB, nén {len(zlib.compress(b, 9)) / 1e6:.1f} MB", flush=True)

    size("đủ như Hà Nội hiện nay", data, areas)
    every = data.ways
    pois, data.pois = data.pois, []
    size("không địa điểm, không hồ/công viên", data, [])
    data.pois = pois
    data.ways = [w for w in every if w.highway.removesuffix("_link") in GROUPS or w.tags.get("name")]
    size("bỏ đường nhỏ không tên", data, areas)
    here = (105.15, 20.52, 106.10, 21.44)  # vùng app đang có
    data.ways = [w for w in every if w.highway.removesuffix("_link") in GROUPS or w.tags.get("name")
                 or (here[0] <= w.coords[0][0] <= here[2] and here[1] <= w.coords[0][1] <= here[3])]
    size("quanh Hà Nội đủ, tỉnh khác bỏ đường nhỏ không tên", data, areas)
    data.ways = [w for w in every if w.highway.removesuffix("_link") in GROUPS]
    data.pois = []
    size("chỉ đường chính", data, [])
    step("đóng gói")


if __name__ == "__main__":
    main(sys.argv[1])
