import Toybox.Communications;
import Toybox.Lang;
import Toybox.System;
import Toybox.WatchUi;

// Phiên dẫn đường dùng chung cho màn mũi tên và trang bản đồ: nhận thông điệp từ điện thoại
// (protocol/messages.md) và giữ trạng thái mới nhất, dù đang mở trang nào.
class Session {
    const STALE_MS = 15000;

    var state as NavState;
    var live as Boolean = false;     // đã nhận thông điệp thật từ điện thoại
    var ended as Boolean = false;    // Google Maps đã tắt dẫn đường
    var mapOpen as Boolean = false;  // trang bản đồ tự chọn lúc vẽ lại (vẽ dày dễ nhấp nháy)
    private var _lastRxMs as Number = 0;

    function initialize() {
        state = new NavState();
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
        if (!live) {
            live = true;
            state = new NavState();
        }
        _lastRxMs = System.getTimer();
        if (k.equals("c")) {
            var x = data.get("x");
            if (x instanceof String && x.equals("end")) {
                ended = true;
            }
        } else if (k.equals("g") || k.equals("s")) {
            ended = false;
            state.apply(data);
        }
        if (!mapOpen) {
            WatchUi.requestUpdate();
        }
    }

    // Số giây im lặng nếu đã coi là mất tín hiệu; 0 nếu vẫn ổn hoặc đang chạy dữ liệu mẫu.
    function silentSeconds() as Number {
        if (!live || ended) {
            return 0;
        }
        var ms = System.getTimer() - _lastRxMs;
        return (ms > STALE_MS) ? ms / 1000 : 0;
    }
}
