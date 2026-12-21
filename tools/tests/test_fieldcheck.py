from gnavtools import fieldcheck


def test_groups_and_selection(mini):
    fieldcheck_min = fieldcheck.MIN_LENGTH_M
    fieldcheck.MIN_LENGTH_M = 0.0
    try:
        routes = fieldcheck.build_routes(mini, None)
    finally:
        fieldcheck.MIN_LENGTH_M = fieldcheck_min
    names = {r.name for r in routes}
    # Lối đi bộ và đường không tên không được chọn.
    assert "Lối đi bộ" not in names
    groups = {r.name: fieldcheck.group_of(r) for r in routes}
    # Đại lộ Thăng Long có 80 trong OSM, khác mặc định trong đô thị.
    assert groups.get("Đại lộ Thăng Long") == "khac"
    picked = fieldcheck.select(routes, {"khac": 1, "khop": 1, "thieu": 1})
    assert len(picked) <= 3
    rows = fieldcheck.rows(picked)
    assert all(r["ban_do"].startswith("https://www.openstreetmap.org/") for r in rows)
    assert [r["stt"] for r in rows] == [str(i) for i in range(1, len(rows) + 1)]
