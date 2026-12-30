"""Liệt kê nguyên thẻ của mọi điểm biển báo và camera trong OSM, để quyết định kho dữ liệu lấy gì.

Chỉ để đo; app không dùng trực tiếp. Cách dùng: signs.py <north.osm.pbf>
"""

import json
import sys
from collections import Counter

import osmium

from gnavtools import osmload

path = sys.argv[1]
nodes, near = [], {}
for o in osmium.FileProcessor(path, osmium.osm.NODE):
    t = {x.k: x.v for x in o.tags}
    sign = any(k == "traffic_sign" or k.startswith("traffic_sign:") for k in t)
    surveillance = t.get("man_made") == "surveillance"
    if sign or surveillance or osmload.is_camera_node(t) or t.get("highway") == "speed_camera":
        nodes.append((o.id, round(o.location.lon, 6), round(o.location.lat, 6), str(o.timestamp)[:10], t))
ids = {n[0] for n in nodes}
keys, source, conditional = Counter(), Counter(), Counter()
for w in osmium.FileProcessor(path, osmium.osm.WAY):
    t = w.tags
    if "highway" not in t:
        continue
    for k in t:
        if k.k.startswith(("traffic_sign", "source:maxspeed", "maxspeed:type")):
            source[f"{k.k}={k.v}"] += 1
        if "maxspeed" in k.k:
            keys[k.k] += 1
        if k.k.endswith(":conditional"):
            conditional[f"{k.k}={k.v}"] += 1
    for n in w.nodes:
        if n.ref in ids:
            near[n.ref] = [w.id, t.get("name", ""), t.get("highway")]
for n in nodes:
    print("DIEM", json.dumps([*n, near.get(n[0])], ensure_ascii=False))
for r in osmium.FileProcessor(path, osmium.osm.RELATION):
    if r.tags.get("type") == "enforcement":
        print("QUANHE", r.id, {x.k: x.v for x in r.tags}, [(m.type, m.ref, m.role) for m in r.members])
print("KHOA", keys.most_common(40))
print("NGUON", source.most_common(40))
print("THEOGIO", conditional.most_common(40))
