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
    var guiding as Boolean = true;   // đang có chỉ dẫn rẽ (dữ liệu mẫu cũng tính là có)
    var driving as Boolean = false;  // điện thoại đang gửi tốc độ, kể cả khi không đặt điểm đến
    var cameras as Array<Number> = [] as Array<Number>; // lat, lon xen kẽ, độ x 100000
    var camerasVersion as Number = 0;
    var route as Array<Number> = [] as Array<Number>;   // hình tuyến: lat, lon xen kẽ, độ x 100000
    var routeVersion as Number = 0;
    private var _chunks as Dictionary<Number, Array<Number>> = {} as Dictionary<Number, Array<Number>>;
    private var _chunksId as Number = -1;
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
            guiding = false;
            state = new NavState();
        }
        _lastRxMs = System.getTimer();
        if (k.equals("c")) {
            var x = data.get("x");
            if (x instanceof String && x.equals("end")) {
                guiding = false;
                _chunksId = -1;
                if (route.size() > 0) {
                    route = [] as Array<Number>;
                    routeVersion += 1;
                }
            } else if (x instanceof String && x.equals("stop")) {
                driving = false;
                state.clearSpeed();
            }
        } else if (k.equals("g")) {
            guiding = true;
            state.apply(data);
        } else if (k.equals("s")) {
            driving = true;
            state.apply(data);
        } else if (k.equals("a")) {
            var p = data.get("p");
            if (p instanceof String) {
                Alerts.play(p);
            }
        } else if (k.equals("p")) {
            var q = data.get("q");
            if (q instanceof Array) {
                cameras = q as Array<Number>;
                camerasVersion += 1;
            }
        } else if (k.equals("r")) {
            onRouteChunk(data);
        }
        if (!mapOpen) {
            WatchUi.requestUpdate();
        }
    }

    // Tuyến tới thành nhiều khối; đủ khối cùng số hiệu mới vẽ.
    private function onRouteChunk(data as Dictionary) as Void {
        var id = data.get("id");
        var i = data.get("i");
        var of = data.get("of");
        var q = data.get("q");
        if (!(id instanceof Number) || !(i instanceof Number) || !(of instanceof Number) || !(q instanceof Array)) {
            return;
        }
        if (id != _chunksId) {
            _chunksId = id;
            _chunks = {} as Dictionary<Number, Array<Number>>;
        }
        _chunks.put(i, q as Array<Number>);
        if (_chunks.size() < of) {
            return;
        }
        var all = [] as Array<Number>;
        for (var n = 0; n < of; n++) {
            var part = _chunks.get(n);
            if (part == null) {
                return;
            }
            all.addAll(part);
        }
        _chunks = {} as Dictionary<Number, Array<Number>>;
        route = all;
        routeVersion += 1;
    }

    // Số giây im lặng nếu đã coi là mất tín hiệu; 0 nếu vẫn ổn hoặc đang chạy dữ liệu mẫu.
    function silentSeconds() as Number {
        if (!live || !(guiding || driving)) {
            return 0;
        }
        var ms = System.getTimer() - _lastRxMs;
        return (ms > STALE_MS) ? ms / 1000 : 0;
    }
}
