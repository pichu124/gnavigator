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
// Lúc mở app chỉ báo đang nối; mọi thứ hiện ra đều theo điện thoại (app gnavigator). Đứt kết nối, hoặc quá 15 giây
// không nhận gì, thì báo ở dòng trên cùng và làm mờ chỉ dẫn cũ.
//
// Dữ liệu mẫu chỉ chạy khi người dùng bấm nút lúc chưa nối: mỗi giây trừ 12 m (khoảng 43 km/h).
// Nút lên: bước sau, kèm kiểu rung. Nút Start: tạm dừng.
// Nút xuống: bản đồ chạy theo xe (LiveMap).
class GnavView extends WatchUi.View {
    const ACCENT = 0x00A3FF;
    const RING_BG = 0x262626;
    const STEP_PER_TICK_M = 12;
    const LEAVE_MS = 3000;
    const OLD_COLOR = 0x8A8A8A; // chỉ dẫn cũ khi mất liên lạc

    private var _session as Session;
    private var _steps as Array<Dictionary>;
    private var _index as Number = 0;
    private var _timer as Timer.Timer?;
    private var _paused as Boolean = false;
    private var _leaveMs as Number?; // vừa bấm Back giữa chuyến lúc nào

    function initialize(session as Session) {
        View.initialize();
        _session = session;
        _steps = DemoData.steps();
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

    private function startDemo() as Void {
        _session.demo = true;
        _session.guiding = true;
        _paused = false;
        load(0);
        WatchUi.requestUpdate();
    }

    // Bấm nút Lên lúc chưa nối: mở dữ liệu mẫu, rồi sang từng bước và rung kiểu của bước đó, để làm quen.
    function nextWithVibration() as Void {
        _session.touched();
        if (_session.live) {
            return;
        }
        if (_session.demo) {
            load(_index + 1);
        } else {
            startDemo();
        }
        Alerts.play(_session.state.maneuver);
    }

    function togglePause() as Void {
        _session.touched();
        if (_session.live) {
            return;
        }
        if (_session.demo) {
            _paused = !_paused;
            WatchUi.requestUpdate();
        } else {
            startDemo();
        }
    }

    // Thoát giữa chuyến là mất hết rung, mà tay áo quệt màn cũng thành Back: lần đầu chỉ hỏi.
    function mayLeave() as Boolean {
        if (!_session.travelling() || askingToLeave()) {
            return true;
        }
        _leaveMs = System.getTimer();
        WatchUi.requestUpdate();
        return false;
    }

    private function askingToLeave() as Boolean {
        var at = _leaveMs;
        return at != null && System.getTimer() - at < LEAVE_MS;
    }

    function onTick() as Void {
        _session.tick();
        if (!_session.demo) {
            if (Screen.on()) {
                WatchUi.requestUpdate(); // số mét trừ dần, và dòng "mất tín hiệu" hiện đúng lúc
            }
            return;
        }
        if (_paused) {
            return;
        }
        var d = _session.state.stepM - STEP_PER_TICK_M;
        if (d < 0) {
            load(_index + 1);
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

        if (!_session.live && !_session.demo) {
            drawWaiting(dc, w, h);
            return;
        }
        if (!_session.guiding) {
            drawFree(dc, w, h);
            drawLeave(dc, w, h);
            return;
        }
        var stale = _session.stale();
        var left = _session.stepNow();
        drawProgressRing(dc, cx, h / 2, cx - 6);

        // Giờ đến · quãng còn lại
        var remain = Format.distance(_session.state.remainM);
        var top = Format.clock(_session.state.etaMin);
        if (_session.state.remainM >= 0) {
            top = top + " · " + remain[0] + " " + remain[1];
        }
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        if (_session.demo) {
            top = _paused ? "MẪU · dừng" : "MẪU";
            dc.setColor(Graphics.COLOR_YELLOW, Graphics.COLOR_TRANSPARENT);
        } else if (stale) {
            top = lostText(); // không kèm số giây: chuỗi dài bị cắt ở mép tròn trên đồng hồ thật
            dc.setColor(Graphics.COLOR_RED, Graphics.COLOR_TRANSPARENT);
        } else if (_session.over() && _session.state.speedKmh >= 0) {
            top = _session.state.speedKmh + " km/h";
            dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        }
        dc.drawText(cx, (h * 0.115).toNumber(), Graphics.FONT_TINY, top,
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);

        // Mũi tên
        Arrows.draw(dc, _session.state.maneuver, cx, (h * 0.28).toNumber(), 1.0 * w / 454.0, _session.state.exitTurn,
            stale ? OLD_COLOR : Graphics.COLOR_WHITE);

        // Khoảng cách tới lượt rẽ: số lớn + đơn vị nhỏ
        dc.setColor(stale ? OLD_COLOR : Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        var distY = (h * 0.50).toNumber();
        if (_session.state.noStep()) {
            // Đang tìm lại đường: không có khoảng cách nào để hiện, tên đường bên dưới nói rõ.
        } else if (left < 0) {
            dc.drawText(cx, distY, Graphics.FONT_LARGE, "Đang tới",
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        } else {
            var dist = Format.distance(left);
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
        var parts = TextFit.splitNext(_session.state.road);
        if (askingToLeave()) {
            drawLeave(dc, w, h);
        } else if (parts[1].length() > 0) {
            drawRoad(dc, w, h, parts[0], 1, 0);
            drawRoad(dc, w, h, parts[1], 1, 1);
        } else {
            drawRoad(dc, w, h, _session.state.road, 2, 0);
        }
        drawSigns(dc, w, h);
    }

    // Tên đường ở nửa dưới, bắt đầu từ dòng first. Dòng dưới hẹp hơn vì mặt tròn.
    private function drawRoad(dc as Graphics.Dc, w as Number, h as Number, text as String, count as Number, first as Number) as Void {
        var fonts = [Graphics.FONT_MEDIUM, Graphics.FONT_SMALL, Graphics.FONT_TINY, Graphics.FONT_XTINY] as Array<Graphics.FontDefinition>;
        var lineH = dc.getFontHeight(fonts[0]);
        var widths = [(w * 0.76).toNumber(), (w * 0.62).toNumber()] as Array<Number>;
        var room = (count == 2) ? widths : [widths[first]] as Array<Number>;
        TextFit.draw(dc, text, w / 2, (h * 0.61).toNumber() + lineH / 2 + first * lineH, lineH, fonts, room);
    }

    private function drawLeave(dc as Graphics.Dc, w as Number, h as Number) as Void {
        if (!askingToLeave()) {
            return;
        }
        dc.setColor(Graphics.COLOR_YELLOW, Graphics.COLOR_TRANSPARENT);
        drawRoad(dc, w, h, "Bấm lần nữa để thoát", 2, 0);
    }

    private function lostText() as String {
        return _session.connected() ? "Mất tín hiệu" : "Mất kết nối";
    }

    // Chưa nhận được gì từ điện thoại: nói rõ, không hiện gì giống chỉ dẫn.
    private function drawWaiting(dc as Graphics.Dc, w as Number, h as Number) as Void {
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        var lines = _session.connected() ? ["Đang chờ", "gnavigator", "trên điện thoại"] : ["Chưa nối được", "với điện thoại"];
        var lineH = dc.getFontHeight(Graphics.FONT_SMALL);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        for (var i = 0; i < lines.size(); i++) {
            dc.drawText(w / 2, (h * 0.33).toNumber() + i * lineH, Graphics.FONT_SMALL, lines[i], center);
        }
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, (h * 0.78).toNumber(), Graphics.FONT_XTINY, "Start: xem thử", center);
    }

    function drawSigns(dc as Graphics.Dc, w as Number, h as Number) as Void {
        Signs.speed(dc, _session.state, _session.over(), (w * 0.11).toNumber(), (h * 0.50).toNumber(), (30 * w / 454.0).toNumber());
        if (!_session.stale()) {
            Signs.camera(dc, _session.state, (w * 0.875).toNumber(), (h * 0.48).toNumber(), w / 454.0);
        }
        var text = "";
        if (_session.guiding && _session.gpsLost() && !_session.stale()) {
            text = "Mất GPS"; // tốc độ và camera không còn đúng, mà chỉ dẫn rẽ vẫn hiện như thường
        } else if (_session.live && !System.getDeviceSettings().vibrateOn) {
            text = "Tắt rung"; // cài đặt chung của đồng hồ: mọi cảnh báo đều im
        }
        dc.setColor(Graphics.COLOR_YELLOW, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, (h * 0.92).toNumber(), Graphics.FONT_XTINY, text,
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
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
        drawRing(dc, cx, h / 2, cx - 6);

        var silent = _session.stale();
        var lost = _session.gpsLost();
        dc.setColor(silent ? Graphics.COLOR_RED : (lost ? Graphics.COLOR_YELLOW : Graphics.COLOR_LT_GRAY), Graphics.COLOR_TRANSPARENT);
        dc.drawText(cx, (h * 0.20).toNumber(), Graphics.FONT_TINY, silent ? lostText() : (lost ? "Mất GPS" : "km/h"), center);
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(cx, (h * 0.40).toNumber(), Graphics.FONT_NUMBER_HOT,
            (state.speedKmh < 0 || silent) ? "--" : state.speedKmh.toString(), center);

        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        if (!askingToLeave()) {
            drawRoad(dc, w, h, state.hereRoad, 2, 0);
        }
        drawSigns(dc, w, h);
    }

    // Vành nền. Đang vượt tốc độ: đỏ và dày, để liếc là thấy, cả với người khó phân biệt màu đỏ.
    private function drawRing(dc as Graphics.Dc, cx as Number, cy as Number, r as Number) as Void {
        var over = _session.over();
        dc.setPenWidth(over ? 16 : 8);
        dc.setColor(over ? Graphics.COLOR_RED : RING_BG, Graphics.COLOR_TRANSPARENT);
        dc.drawCircle(cx, cy, over ? r - 2 : r);
        dc.setPenWidth(1);
    }

    private function drawProgressRing(dc as Graphics.Dc, cx as Number, cy as Number, r as Number) as Void {
        drawRing(dc, cx, cy, r);
        if (_session.over()) {
            return; // vành tiến độ đè lên thì gần chỗ rẽ không còn thấy đỏ
        }
        dc.setPenWidth(8);
        var p = _session.state.progress(_session.stepNow());
        dc.setColor(_session.stale() ? OLD_COLOR : ACCENT, Graphics.COLOR_TRANSPARENT);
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
