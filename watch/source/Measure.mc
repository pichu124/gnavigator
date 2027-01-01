import Toybox.Communications;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

// So hai cách lấy một khối bản đồ: đồng hồ tự tải từ máy chủ nhỏ trên điện thoại, và nhận bằng tin nhắn như hiện nay.
// Mỗi cách 5 lần, lần lượt, không chồng lên nhau. Xem protocol/messages.md, mục try.
class SpeedTest {
    const TIMES = 5;
    const WAIT_MS = 15000;             // không thấy trả lời thì tính là hỏng

    var note as String = "Start: đo đường truyền";
    var web as String = "";
    var message as String = "";
    var running as Boolean = false;

    private var _session as Session;
    private var _url as String?;
    private var _step as Number = 0;   // 0 xin địa chỉ, 1–5 tải, 6–10 tin nhắn
    private var _sentMs as Number = 0;
    private var _sum as Number = 0;
    private var _ok as Number = 0;
    private var _error as Number = 0;

    function initialize(session as Session) {
        _session = session;
    }

    function start() as Void {
        if (running) {
            return;
        }
        if (_session.travelling()) {
            note = "Dừng chỉ đường rồi đo";
            return;
        }
        if (!_session.connected()) {
            note = "Chưa nối điện thoại";
            return;
        }
        running = true;
        note = "Đang đo…";
        web = "";
        message = "";
        _url = null;
        _step = 0;
        _sum = 0;
        _ok = 0;
        _error = 0;
        send();
    }

    private function send() as Void {
        _sentMs = System.getTimer();
        var url = _url;
        if (_step >= 1 && _step <= TIMES && url != null) {
            Communications.makeWebRequest(url, null, {
                :method => Communications.HTTP_REQUEST_METHOD_GET,
                :responseType => Communications.HTTP_RESPONSE_CONTENT_TYPE_JSON,
                :context => _step
            }, method(:onWeb));
        } else {
            Communications.transmit({"k" => "try", "i" => (_step == 0) ? 0 : _step - TIMES}, null, new Quiet());
        }
    }

    function onWeb(code as Number, data as Dictionary or String or Null, context as Object) as Void {
        if (!running || !(context instanceof Number) || context != _step) {
            return; // trả lời muộn của lần đã bỏ
        }
        if (code == 200 && data instanceof Dictionary && data.get("q") instanceof Array) {
            next(true);
        } else {
            _error = code;
            next(false);
        }
    }

    function onReply(data as Dictionary) as Void {
        var i = data.get("i");
        if (!running || !(i instanceof Number)) {
            return;
        }
        if (i == 0 && _step == 0) {
            var u = data.get("u");
            if (u instanceof String) {
                _url = u;
                _step = 1;
                send();
            }
        } else if (_step > TIMES && i == _step - TIMES) {
            var q = data.get("q");
            next((q instanceof Array) ? true : false);
        }
    }

    // Gọi đều từ trang đo.
    function tick() as Void {
        if (!running || System.getTimer() - _sentMs < WAIT_MS) {
            return;
        }
        if (_step == 0) {
            running = false;
            note = "Điện thoại không trả lời";
        } else {
            next(false);
        }
    }

    private function next(ok as Boolean) as Void {
        if (ok) {
            _ok++;
            _sum += System.getTimer() - _sentMs;
        }
        if (_step == TIMES) {
            web = result();
            _sum = 0;
            _ok = 0;
            _error = 0;
        } else if (_step == 2 * TIMES) {
            message = result();
            running = false;
            note = "Đo xong";
            return;
        }
        _step++;
        send();
    }

    private function result() as String {
        if (_ok == 0) {
            return "hỏng" + (_error != 0 ? " (" + _error + ")" : "");
        }
        return (_sum / 1000.0 / _ok).format("%.2f") + " giây" + (_ok < TIMES ? ", hỏng " + (TIMES - _ok) : "");
    }
}

// Trang đo: bản đồ vẽ mượt tới đâu trên chính đồng hồ này, và đường truyền nào nhanh hơn.
class MeasureView extends WatchUi.View {
    private var _map as LiveMap;
    private var _session as Session;
    private var _test as SpeedTest;
    private var _timer as Timer.Timer?;
    private var _told as Boolean = false;

    function initialize(map as LiveMap, session as Session) {
        View.initialize();
        _map = map;
        _session = session;
        _test = new SpeedTest(session);
    }

    function onShow() as Void {
        _session.speedTest = _test;
        var t = new Timer.Timer();
        t.start(method(:onTick), 500, true);
        _timer = t;
    }

    function onHide() as Void {
        _session.speedTest = null;
        var t = _timer;
        if (t != null) {
            t.stop();
        }
        _timer = null;
        tell();
    }

    function onTick() as Void {
        _session.tick();
        _test.tick();
        if (_test.message.length() > 0 && !_test.running) {
            tell();
        }
        WatchUi.requestUpdate();
    }

    function start() as Void {
        _told = false;
        _test.start();
        WatchUi.requestUpdate();
    }

    function toggle() as Void {
        _map.setSmooth(!_map.smooth);
        WatchUi.requestUpdate();
    }

    // Gửi kết quả sang điện thoại một lần, để khỏi phải chép tay.
    private function tell() as Void {
        if (_told || !_session.connected() || (_map.meter.count == 0 && _test.message.length() == 0)) {
            return;
        }
        _told = true;
        var rows = lines();
        var text = "";
        for (var i = 0; i < rows.size(); i++) {
            text += (i > 0 ? "; " : "") + rows[i];
        }
        Communications.transmit({"k" => "tr", "x" => text}, null, new Quiet());
    }

    private function lines() as Array<String> {
        var m = _map.meter;
        var p = _map.paint;
        var fps = m.perSecond();
        return [
            (fps > 0) ? fps.format("%.1f") + " hình mỗi giây" : "Chưa chạy để đo hình",
            "Vẽ " + m.average() + " ms, lâu nhất " + m.worstMs,
            !_map.smooth ? "Vẽ sẵn: tắt" : ((p == null) ? "Vẽ sẵn: bật" : ((p.size == 0) ? "Vẽ sẵn: thiếu bộ nhớ" : "Vẽ sẵn: " + p.size + ", " + p.buildMs + " ms")),
            "Tự tải: " + (_test.web.length() > 0 ? _test.web : "--"),
            "Tin nhắn: " + (_test.message.length() > 0 ? _test.message : "--")
        ] as Array<String>;
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_BLACK);
        dc.clear();
        dc.setColor(0x2E8BFF, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, (h * 0.12).toNumber(), Graphics.FONT_XTINY, "Đo bản đồ", center);
        var rows = lines();
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        for (var i = 0; i < rows.size(); i++) {
            dc.drawText(w / 2, (h * (0.225 + 0.103 * i)).toNumber(), Graphics.FONT_XTINY, rows[i], center);
        }
        dc.setColor(Graphics.COLOR_YELLOW, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, (h * 0.755).toNumber(), Graphics.FONT_XTINY, _test.note, center);
        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawText(w / 2, (h * 0.855).toNumber(), Graphics.FONT_XTINY, "Xuống: " + (_map.smooth ? "tắt" : "bật") + " vẽ sẵn", center);
    }
}

// Start: đo đường truyền. Xuống: bật tắt cách vẽ sẵn. Lên, Back: về bản đồ.
class MeasureDelegate extends WatchUi.BehaviorDelegate {
    private var _view as MeasureView;

    function initialize(view as MeasureView) {
        BehaviorDelegate.initialize();
        _view = view;
    }

    function onKey(event as WatchUi.KeyEvent) as Boolean {
        if (event.getKey() != WatchUi.KEY_ENTER) {
            return false;
        }
        _view.start();
        return true;
    }

    function onNextPage() as Boolean {
        _view.toggle();
        return true;
    }

    function onPreviousPage() as Boolean {
        Pages.showLive();
        return true;
    }

    function onBack() as Boolean {
        Pages.showLive();
        return true;
    }
}
