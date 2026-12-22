import Toybox.Communications;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

// Màn dẫn đường mẫu (bài thử 4), bố cục theo docs/plan.md, mục "Màn dẫn đường":
// từ trên xuống: giờ đến và quãng còn lại; mũi tên; khoảng cách tới lượt rẽ; tên đường tối đa hai dòng.
// Vành ngoài là tiến độ tới lượt rẽ. Biển tốc độ ở giữa mép trái (đỏ khi vượt, xám khi chưa xác nhận),
// camera ở giữa mép phải; spec đặt ở góc dưới nhưng ở đó tên đường 2 dòng bị đè (lần chạy 4).
//
// Chế độ thật: khi nhận thông điệp đầu tiên từ điện thoại (app gnavigator), bỏ dữ liệu mẫu và chỉ
// hiện theo điện thoại. Quá STALE_MS không nhận gì thì dòng trên cùng báo mất tín hiệu.
//
// Chế độ mẫu: mỗi giây trừ 12 m (khoảng 43 km/h). Nút lên/xuống: bước trước/sau. Nút Start: tạm dừng.
class GnavView extends WatchUi.View {
    const ACCENT = 0x00A3FF;
    const RING_BG = 0x262626;
    const STEP_PER_TICK_M = 12;
    const STALE_MS = 15000;

    private var _state as NavState;
    private var _steps as Array<Dictionary>;
    private var _index as Number = 0;
    private var _timer as Timer.Timer?;
    private var _paused as Boolean = false;
    private var _live as Boolean = false;     // đã nhận thông điệp thật từ điện thoại
    private var _ended as Boolean = false;    // Google Maps đã tắt dẫn đường
    private var _lastRxMs as Number = 0;

    function initialize() {
        View.initialize();
        _state = new NavState();
        _steps = DemoData.steps();
        load(0);
        if (Communications has :registerForPhoneAppMessages) {
            Communications.registerForPhoneAppMessages(method(:onPhone));
        }
    }

    function onPhone(msg as Communications.PhoneAppMessage) as Void {
        var data = msg.data;
        if (!(data instanceof Dictionary)) {
            return;
        }
        var k = data.get("k");
        if (!(k instanceof String)) {
            return;
        }
        if (!_live) {
            _live = true;
            _paused = false;
            _state = new NavState();
        }
        _lastRxMs = System.getTimer();
        if (k.equals("c")) {
            var x = data.get("x");
            if (x instanceof String && x.equals("end")) {
                _ended = true;
            }
        } else if (k.equals("g") || k.equals("s")) {
            _ended = false;
            _state.apply(data);
        }
        WatchUi.requestUpdate();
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
        _state.stepTotalM = 0;
        _state.apply(_steps[_index]);
        WatchUi.requestUpdate();
    }

    function next() as Void {
        if (_live) {
            return;
        }
        load(_index + 1);
    }

    function previous() as Void {
        if (_live) {
            return;
        }
        load(_index - 1);
    }

    function togglePause() as Void {
        _paused = !_paused;
        WatchUi.requestUpdate();
    }

    function onTick() as Void {
        if (_live) {
            WatchUi.requestUpdate(); // để dòng "mất tín hiệu" cập nhật số giây
            return;
        }
        if (_paused) {
            return;
        }
        var d = _state.stepM - STEP_PER_TICK_M;
        if (d < 0) {
            next();
            return;
        }
        var msg = {"m" => _state.maneuver, "d" => d, "n" => _state.road,
            "rm" => _state.remainM - STEP_PER_TICK_M};
        if (_state.cameraM >= 0) {
            msg["cam"] = (_state.cameraM > STEP_PER_TICK_M) ? _state.cameraM - STEP_PER_TICK_M : -1;
        }
        _state.apply(msg);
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

        drawProgressRing(dc, cx, h / 2, cx - 6);

        // Giờ đến · quãng còn lại
        var remain = Format.distance(_state.remainM);
        var top = Format.clock(_state.etaMin);
        if (_state.remainM >= 0) {
            top = top + " · " + remain[0] + " " + remain[1];
        }
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        if (_live) {
            var silentMs = System.getTimer() - _lastRxMs;
            if (silentMs > STALE_MS) {
                top = "Mất tín hiệu " + (silentMs / 1000).toString() + " s";
                dc.setColor(Graphics.COLOR_RED, Graphics.COLOR_TRANSPARENT);
            }
        }
        dc.drawText(cx, (h * 0.115).toNumber(), Graphics.FONT_TINY, top,
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);

        // Mũi tên
        Arrows.draw(dc, _state.maneuver, cx, (h * 0.28).toNumber(), 1.0 * w / 454.0);

        // Khoảng cách tới lượt rẽ: số lớn + đơn vị nhỏ
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        var distY = (h * 0.50).toNumber();
        if (_ended) {
            dc.drawText(cx, distY, Graphics.FONT_MEDIUM, "Hết dẫn đường",
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        } else if (_state.stepM < 0) {
            dc.drawText(cx, distY, Graphics.FONT_LARGE, "Đang tới",
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        } else {
            var dist = Format.distance(_state.stepM);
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

        // Tên đường, tối đa hai dòng
        var font = Graphics.FONT_MEDIUM;
        var lineH = dc.getFontHeight(font);
        var lines = wrapWords(dc, _state.road, font, (w * 0.70).toNumber(), 2);
        var y = (h * 0.61).toNumber() + lineH / 2;
        for (var i = 0; i < lines.size(); i++) {
            dc.drawText(cx, y + i * lineH, font, lines[i],
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        }

        drawSpeedSign(dc, (w * 0.11).toNumber(), (h * 0.50).toNumber(), (30 * w / 454.0).toNumber());
        if (_state.cameraM >= 0) {
            drawCamera(dc, (w * 0.89).toNumber(), (h * 0.48).toNumber(), w / 454.0);
        }

        if (!_live) {
            dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
            dc.drawText(cx, (h * 0.95).toNumber(), Graphics.FONT_XTINY, (_paused ? "mẫu · tạm dừng" : "mẫu"),
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        }
    }

    function drawProgressRing(dc as Graphics.Dc, cx as Number, cy as Number, r as Number) as Void {
        dc.setPenWidth(8);
        dc.setColor(RING_BG, Graphics.COLOR_TRANSPARENT);
        dc.drawCircle(cx, cy, r);
        var p = _state.progress();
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

    // Biển giới hạn tốc độ: viền đỏ nền trắng; đang vượt: nền đỏ chữ trắng; chưa xác nhận: viền xám.
    function drawSpeedSign(dc as Graphics.Dc, x as Number, y as Number, r as Number) as Void {
        if (_state.limit <= 0) {
            return;
        }
        var ring = _state.limitConfirmed ? Graphics.COLOR_RED : Graphics.COLOR_DK_GRAY;
        dc.setColor(_state.over ? Graphics.COLOR_RED : ring, Graphics.COLOR_TRANSPARENT);
        dc.fillCircle(x, y, r);
        dc.setColor(_state.over ? Graphics.COLOR_RED : Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.fillCircle(x, y, r - (r / 5) - 1);
        dc.setColor(_state.over ? Graphics.COLOR_WHITE : Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
        var signFont = (_state.limit >= 100) ? Graphics.FONT_XTINY : Graphics.FONT_TINY;
        dc.drawText(x, y, signFont, _state.limit.toString(),
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    // Biểu tượng camera vàng và khoảng cách bên dưới.
    function drawCamera(dc as Graphics.Dc, x as Number, y as Number, s as Float) as Void {
        var bw = (40 * s).toNumber();
        var bh = (26 * s).toNumber();
        dc.setColor(Graphics.COLOR_YELLOW, Graphics.COLOR_TRANSPARENT);
        dc.fillRoundedRectangle(x - bw / 2, y - bh / 2 - (6 * s).toNumber(), bw, bh, (5 * s).toNumber());
        dc.fillRectangle(x - (8 * s).toNumber(), y - bh / 2 - (11 * s).toNumber(), (16 * s).toNumber(), (6 * s).toNumber());
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
        dc.fillCircle(x, y - (6 * s).toNumber(), (8 * s).toNumber());
        var d = Format.distance(_state.cameraM);
        dc.setColor(Graphics.COLOR_YELLOW, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, y + (22 * s).toNumber(), Graphics.FONT_XTINY, d[0] + " " + d[1],
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    // Ngắt theo từ, tối đa maxLines dòng, mỗi dòng không rộng quá maxW.
    // Phần không vừa ở dòng cuối được thay bằng dấu "…".
    function wrapWords(dc as Graphics.Dc, text as String, font as Graphics.FontType,
            maxW as Number, maxLines as Number) as Array<String> {
        var words = [] as Array<String>;
        var rest = text;
        var idx = rest.find(" ");
        while (idx != null) {
            words.add(rest.substring(0, idx) as String);
            rest = rest.substring(idx + 1, rest.length()) as String;
            idx = rest.find(" ");
        }
        words.add(rest);

        var lines = [] as Array<String>;
        var current = "";
        for (var i = 0; i < words.size(); i++) {
            var candidate = current.length() == 0 ? words[i] : current + " " + words[i];
            if (dc.getTextWidthInPixels(candidate, font) <= maxW || current.length() == 0) {
                current = candidate;
            } else {
                if (lines.size() == maxLines - 1) {
                    current = current + " " + words[i];
                    break;
                }
                lines.add(current);
                current = words[i];
            }
        }
        if (lines.size() == maxLines - 1 && dc.getTextWidthInPixels(current, font) > maxW) {
            current = trimSlash(current);
            while (current.length() > 1 && dc.getTextWidthInPixels(current + "…", font) > maxW) {
                current = current.substring(0, current.length() - 1) as String;
            }
            current = trimSlash(current) + "…";
        }
        lines.add(current);
        for (var j = 0; j < lines.size(); j++) {
            lines[j] = trimSlash(lines[j]);
        }
        return lines;
    }

    // Bỏ dấu "/" treo ở đầu hoặc cuối dòng (tên đường kiểu "Vành đai 2 / Đường Láng" ngắt đúng chỗ "/").
    function trimSlash(line as String) as String {
        var s = line;
        while (s.length() >= 2 && (s.substring(s.length() - 2, s.length()) as String).equals(" /")) {
            s = s.substring(0, s.length() - 2) as String;
        }
        while (s.length() >= 2 && (s.substring(0, 2) as String).equals("/ ")) {
            s = s.substring(2, s.length()) as String;
        }
        return s;
    }
}
