from gnavtools.triplog import is_nav_update, is_rerouting, report, summarize

MAPS = "com.google.android.apps.maps"
NB = "\u00a0"


def nav(t, post, title, text, sub, icon="b4c26271a8972dbf", ongoing=True, category="navigation"):
    return {"t": t, "type": "posted", "pkg": MAPS, "post_time": post, "ongoing": ongoing, "category": category,
            "large_icon": icon, "extras": {"android.title": title, "android.text": text, "android.subText": sub}}


def trip():
    return [
        {"t": 0, "type": "session_start", "device": "X", "android": "16", "app_version": "0.1.4"},
        nav(1000, 900, "Starting navigation…", None, None, icon=None),
        nav(2000, 1900, f"250{NB}m", "Đường Thử", f"3 min · 1.2{NB}km · 7:38 AM ETA"),
        nav(3000, 2950, f"240{NB}m", "Đường Thử", f"3 min · 1.2{NB}km · 7:38 AM ETA", icon="ffffffffffffffff"),
        nav(4000, 3990, "", "Rerouting...", ""),
        {"t": 5000, "type": "location", "fix_time": 4000},
        {"t": 6000, "type": "tick", "gap_ms": 5000, "screen_on": False},
        {"t": 7000, "type": "session_end"},
    ]


def test_filters_match_parser_rules():
    recs = trip()
    assert not is_nav_update(recs[1])
    assert is_nav_update(recs[2])
    assert is_rerouting(recs[4]) and not is_nav_update(recs[4])
    assert not is_nav_update(nav(0, 0, "Usual traffic", "", None, ongoing=False))


def test_summary_counts_and_unknown_icons():
    s = summarize(trip())
    assert s.nav_updates == 2
    assert s.rerouting == 1
    assert s.maps_other == 1
    assert s.maneuvers["RIGHT"] == 1
    assert s.unknown_icons == {"ffffffffffffffff": 1}
    assert s.update_gaps_s == [1.05]
    text = report(s)
    assert "Không thấy đóng băng" in text
    assert "ffffffffffffffff" in text


def test_detects_freeze():
    recs = trip()
    recs[2]["t"] = recs[2]["post_time"] + 60_000
    assert "BỊ ĐÓNG BĂNG" in report(summarize(recs))
