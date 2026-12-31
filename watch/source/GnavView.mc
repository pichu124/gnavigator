import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

// Màn dẫn đường, bố cục theo docs/plan.md, mục "Màn dẫn đường":
// từ trên xuống: giờ đến và quãng còn lại; mũi tên; khoảng cách tới lượt rẽ; tên đường tối đa hai dòng.
// Vành ngoài là tiến độ tới lượt rẽ. Biển tốc độ ở giữa mép trái (đỏ khi vượt, xám khi chưa xác nhận),
// camera ở giữa mép phải; spec đặt ở góc dưới nhưng ở đó tên đường 2 dòng bị đè (lần chạy 4).
//
// Chế độ thật: khi nhận thông điệp đầu tiên từ điện thoại (app gnavigator), bỏ dữ liệu mẫu và chỉ
// hiện theo điện thoại. Quá 15 giây không nhận gì thì dòng trên cùng báo mất tín hiệu.
//
// Chế độ mẫu: mỗi giây trừ 12 m (khoảng 43 km/h). Nút lên: bước sau, kèm kiểu rung. Nút Start: tạm dừng.
// Nút xuống: bản đồ chạy theo xe (LiveMap).
class GnavView extends WatchUi.View {
    const ACCENT = 0x00A3FF;
    const RING_BG = 0x262626;
    const STEP_PER_TICK_M = 12;

    private var _session as Session;
    private var _steps as Array<Dictionary>;
    private var _index as Number = 0;
    private var _timer as Timer.Timer?;
    private var _paused as Boolean = false;

    function initialize(session as Session) {
        View.initialize();
        _session = session;
        _steps = DemoData.steps();
        if (!_session.live) { // điện thoại có thể đã gửi dữ liệu thật ngay lúc mở app
            load(0);
        }
    }

    function session() as Session {
        return _session;
    }

    function onShow() as Void {
        var t = new Timer.Timer();
        t.start(method(:onTick), 1000, true);
        _timer = t;
    }

    function onHide() as Void {
        var t = _timer;
        if (t != null) {
            t.stop();
        }
        _timer = null;
    }

    function load(i as Number) as Void {
        var n = _steps.size();
        _index = ((i % n) + n) % n;
        _session.state.stepTotalM = 0;
        _session.state.apply(_steps[_index]);
        WatchUi.requestUpdate();
    }

    function next() as Void {
        if (_session.live) {
            return;
        }
        load(_index + 1);
    }

    // Bấm nút Lên ở chế độ mẫu: sang bước sau và rung kiểu của bước đó, để làm quen.
    function nextWithVibration() as Void {
        if (!_session.live) {
            next();
            Alerts.play(_session.state.maneuver);
        }
    }

    function togglePause() as Void {
        _paused = !_paused;
        WatchUi.requestUpdate();
    }

    function onTick() as Void {
        if (_session.live) {
            WatchUi.requestUpdate(); // để dòng "mất tín hiệu" hiện đúng lúc
            return;
        }
        if (_paused) {
            return;
        }
        var d = _session.state.stepM - STEP_PER_TICK_M;
        if (d < 0) {
            next();
            return;
        }
        var msg = {"m" => _session.state.maneuver, "d" => d, "n" => _session.state.road,
            "rm" => _session.state.remainM - STEP_PER_TICK_M};
        if (_session.state.cameraM >= 0) {
            msg["cam"] = (_session.state.cameraM > STEP_PER_TICK_M) ? _session.state.cameraM - STEP_PER_TICK_M : -1;
        }
        if (_session.state.maybeCameraM >= 0) {
            msg["cu"] = (_session.state.maybeCameraM > STEP_PER_TICK_M) ? _session.state.maybeCameraM - STEP_PER_TICK_M : -1;
        }
        _session.state.apply(msg);
        WatchUi.requestUpdate();
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        var cx = w / 2;
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
        dc.clear();
        if (dc has :setAntiAlias) {
            dc.setAntiAlias(true);
        }

        if (!_session.guiding) {
            drawFree(dc, w, h);
            return;
        }
        drawProgressRing(dc, cx, h / 2, cx - 6);

        // Giờ đến · quãng còn lại
        var remain = Format.distance(_session.state.remainM);
        var top = Format.clock(_session.state.etaMin);
        if (_session.state.remainM >= 0) {
            top = top + " · " + remain[0] + " " + remain[1];
        }
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        if (_session.silentSeconds() > 0) {
            top = "Mất tín hiệu"; // không kèm số giây: chuỗi dài bị cắt ở mép tròn trên đồng hồ thật
            dc.setColor(Graphics.COLOR_RED, Graphics.COLOR_TRANSPARENT);
        }
        dc.drawText(cx, (h * 0.115).toNumber(), Graphics.FONT_TINY, top,
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);

        // Mũi tên
        Arrows.draw(dc, _session.state.maneuver, cx, (h * 0.28).toNumber(), 1.0 * w / 454.0);

        // Khoảng cách tới lượt rẽ: số lớn + đơn vị nhỏ
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        var distY = (h * 0.50).toNumber();
        if (_session.state.noStep()) {
            // Đang tìm lại đường: không có khoảng cách nào để hiện, tên đường bên dưới nói rõ.
        } else if (_session.state.stepM < 0) {
            dc.drawText(cx, distY, Graphics.FONT_LARGE, "Đang tới",
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        } else {
            var dist = Format.distance(_session.state.stepM);
            var numFont = Graphics.FONT_NUMBER_MEDIUM;
            var unitFont = Graphics.FONT_SMALL;
            var numW = dc.getTextWidthInPixels(dist[0], numFont);
            var unitW = dc.getTextWidthInPixels(dist[1], unitFont);
            var gap = 6;
            var x0 = cx - (numW + gap + unitW) / 2;
            dc.drawText(x0, distY, numFont, dist[0],
                Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
            dc.drawText(x0 + numW + gap, distY + dc.getFontHeight(numFont) / 4, unitFont, dist[1],
                Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        }

        // Tên đường, tối đa hai dòng. Có việc phải làm ngay sau chỗ rẽ thì dòng hai dành cho nó, tên dài không được đẩy mất.
        var font = Graphics.FONT_MEDIUM;
        var lineH = dc.getFontHeight(font);
        var roomW = (w * 0.70).toNumber();
        var y = (h * 0.61).toNumber() + lineH / 2;
        var parts = TextFit.splitNext(_session.state.road);
        var lines = [] as Array<String>;
        if (parts[1].length() > 0) {
            var fonts = [font, Graphics.FONT_SMALL, Graphics.FONT_TINY, Graphics.FONT_XTINY] as Array<Graphics.FontDefinition>;
            TextFit.drawLine(dc, parts[0], cx, y, fonts, roomW);
            TextFit.drawLine(dc, parts[1], cx, y + lineH, fonts, roomW);
        } else {
            lines = TextFit.wrapWords(dc, _session.state.road, font, roomW, 2);
        }
        for (var i = 0; i < lines.size(); i++) {
            dc.drawText(cx, y + i * lineH, font, lines[i],
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        }

        drawSigns(dc, w, h);

        if (!_session.live) {
            dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
            dc.drawText(cx, (h * 0.95).toNumber(), Graphics.FONT_XTINY, (_paused ? "mẫu · tạm dừng" : "mẫu"),
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        }
    }

    function drawSigns(dc as Graphics.Dc, w as Number, h as Number) as Void {
        Signs.speed(dc, _session.state, (w * 0.11).toNumber(), (h * 0.50).toNumber(), (30 * w / 454.0).toNumber());
        Signs.camera(dc, _session.state, (w * 0.89).toNumber(), (h * 0.48).toNumber(), w / 454.0);
        // Mất GPS thì tốc độ và camera không còn đúng: nói ra, vì chỉ dẫn rẽ vẫn hiện như thường.
        if (_session.guiding && _session.gpsLost()) {
            dc.setColor(Graphics.COLOR_YELLOW, Graphics.COLOR_TRANSPARENT);
            dc.drawText(w / 2, (h * 0.94).toNumber(), Graphics.FONT_XTINY, "Mất GPS",
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
            return;
        }
        // Cài đặt chung của đồng hồ tắt rung thì mọi cảnh báo đều im: phải nói ra.
        if (_session.live && !System.getDeviceSettings().vibrateOn) {
            dc.setColor(Graphics.COLOR_YELLOW, Graphics.COLOR_TRANSPARENT);
            dc.drawText(w / 2, (h * 0.94).toNumber(), Graphics.FONT_XTINY, "Đồng hồ tắt rung",
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        }
    }

    // Không có chỉ dẫn rẽ: hiện tốc độ, tên đường đang đi, biển giới hạn và camera.
    function drawFree(dc as Graphics.Dc, w as Number, h as Number) as Void {
        var cx = w / 2;
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        var state = _session.state;
        if (!_session.driving) {
            dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
            dc.drawText(cx, (h * 0.50).toNumber(), Graphics.FONT_MEDIUM, "Hết dẫn đường", center);
            return;
        }
        dc.setPenWidth(8);
        dc.setColor(state.over ? Graphics.COLOR_RED : RING_BG, Graphics.COLOR_TRANSPARENT);
        dc.drawCircle(cx, h / 2, cx - 6);
        dc.setPenWidth(1);

        var silent = _session.silentSeconds() > 0;
        var lost = _session.gpsLost();
        dc.setColor(silent ? Graphics.COLOR_RED : (lost ? Graphics.COLOR_YELLOW : Graphics.COLOR_LT_GRAY), Graphics.COLOR_TRANSPARENT);
        dc.drawText(cx, (h * 0.20).toNumber(), Graphics.FONT_TINY, silent ? "Mất tín hiệu" : (lost ? "Mất GPS" : "km/h"), center);
        dc.setColor(state.over ? Graphics.COLOR_RED : Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(cx, (h * 0.40).toNumber(), Graphics.FONT_NUMBER_HOT,
            (state.speedKmh < 0 || silent) ? "--" : state.speedKmh.toString(), center);

        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        var font = Graphics.FONT_MEDIUM;
        var lineH = dc.getFontHeight(font);
        var lines = TextFit.wrapWords(dc, state.hereRoad, font, (w * 0.70).toNumber(), 2);
        for (var i = 0; i < lines.size(); i++) {
            dc.drawText(cx, (h * 0.61).toNumber() + lineH / 2 + i * lineH, font, lines[i], center);
        }
        drawSigns(dc, w, h);
    }

    function drawProgressRing(dc as Graphics.Dc, cx as Number, cy as Number, r as Number) as Void {
        dc.setPenWidth(8);
        // Đang vượt tốc độ: cả vành nền chuyển đỏ để liếc là thấy.
        dc.setColor(_session.state.over ? Graphics.COLOR_RED : RING_BG, Graphics.COLOR_TRANSPARENT);
        dc.drawCircle(cx, cy, r);
        var p = _session.state.progress();
        dc.setColor(ACCENT, Graphics.COLOR_TRANSPARENT);
        if (p >= 0.999) {
            dc.drawCircle(cx, cy, r);
        } else if (p > 0.005) {
            var end = 90 - (p * 360).toNumber();
            if (end < 0) {
                end += 360;
            }
            dc.drawArc(cx, cy, r, Graphics.ARC_CLOCKWISE, 90, end);
        }
        dc.setPenWidth(1);
    }
}
