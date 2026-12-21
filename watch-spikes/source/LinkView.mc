import Toybox.Communications;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.WatchUi;

// Bài thử 1: điện thoại gửi {"s": số thứ tự, "t": giờ điện thoại, "p": phần đệm}; đồng hồ gửi lại
// {"s", "t", "w": giờ đồng hồ} ngay khi nhận. Điện thoại tính thời gian khứ hồi.
class LinkView extends WatchUi.View {
    private var _rx as Number = 0;
    private var _gaps as Number = 0;
    private var _lastSeq as Number = -1;
    private var _lastBytes as Number = 0;
    private var _txOk as Number = 0;
    private var _txFail as Number = 0;
    private var _lastRxTimer as Number = 0;

    function initialize() {
        View.initialize();
        Communications.registerForPhoneAppMessages(method(:onPhone));
    }

    function reset() as Void {
        _rx = 0;
        _gaps = 0;
        _lastSeq = -1;
        _txOk = 0;
        _txFail = 0;
        WatchUi.requestUpdate();
    }

    function onPhone(msg as Communications.PhoneAppMessage) as Void {
        _rx += 1;
        _lastRxTimer = System.getTimer();
        var data = msg.data;
        if (data instanceof Dictionary) {
            var seq = data["s"];
            if (seq instanceof Number) {
                if (_lastSeq >= 0 && seq != _lastSeq + 1) {
                    _gaps += 1;
                }
                _lastSeq = seq;
            }
            var pad = data["p"];
            _lastBytes = (pad instanceof String) ? pad.length() : 0;
            Communications.transmit({"s" => seq, "t" => data["t"], "w" => _lastRxTimer}, null, new EchoListener(self));
        }
        WatchUi.requestUpdate();
    }

    function onTx(ok as Boolean) as Void {
        if (ok) {
            _txOk += 1;
        } else {
            _txFail += 1;
        }
        WatchUi.requestUpdate();
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_BLACK);
        dc.clear();
        var cx = dc.getWidth() / 2;
        var y = 70;
        var f = Graphics.FONT_SMALL;
        var lh = dc.getFontHeight(f);
        var since = _rx == 0 ? "-" : ((System.getTimer() - _lastRxTimer) / 1000).toString() + " s";
        var lines = [
            "1/3 Liên kết",
            "Nhận: " + _rx + "  mất: " + _gaps,
            "Số cuối: " + _lastSeq,
            "Đệm: " + _lastBytes + " ký tự",
            "Gửi lại: " + _txOk + "  lỗi: " + _txFail,
            "Lần cuối: " + since,
        ];
        for (var i = 0; i < lines.size(); i++) {
            dc.drawText(cx, y + i * lh, f, lines[i], Graphics.TEXT_JUSTIFY_CENTER);
        }
        dc.drawText(cx, dc.getHeight() - 60, Graphics.FONT_XTINY, "Start: đặt lại", Graphics.TEXT_JUSTIFY_CENTER);
    }
}

class EchoListener extends Communications.ConnectionListener {
    private var _view as LinkView;

    function initialize(view as LinkView) {
        ConnectionListener.initialize();
        _view = view;
    }

    function onComplete() as Void {
        _view.onTx(true);
    }

    function onError() as Void {
        _view.onTx(false);
    }
}
