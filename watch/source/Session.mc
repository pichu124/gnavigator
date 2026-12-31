import Toybox.Communications;
import Toybox.Lang;
import Toybox.System;
import Toybox.WatchUi;

// Một mảnh bản đồ quanh xe: gốc (1/100000 độ) và các điểm, mỗi điểm gói trong một số.
class RoadPiece {
    var lat as Number;
    var lon as Number;
    var points as Array<Number>;
    var unit as Number; // toạ độ điểm tính bằng mấy mét

    function initialize(la as Number, lo as Number, q as Array<Number>, u as Number) {
        lat = la;
        lon = lo;
        points = q;
        unit = u;
    }
}

// Gom các khối của một hình (tuyến, mảnh bản đồ); đủ khối cùng số hiệu mới dùng được.
class ChunkBox {
    private var _id as Number = -1;
    private var _parts as Dictionary<Number, Array<Number>> = {} as Dictionary<Number, Array<Number>>;

    function initialize() {
    }

    function forget() as Void {
        _id = -1;
    }

    // Trả về toàn bộ hình khi khối cuối cùng tới, còn lại trả về null.
    function add(data as Dictionary) as Array<Number>? {
        var id = data.get("id");
        var i = data.get("i");
        var of = data.get("of");
        var q = data.get("q");
        if (!(id instanceof Number) || !(i instanceof Number) || !(of instanceof Number) || !(q instanceof Array)) {
            return null;
        }
        if (id != _id) {
            _id = id;
            _parts = {} as Dictionary<Number, Array<Number>>;
        }
        _parts.put(i, q as Array<Number>);
        if (_parts.size() < of) {
            return null;
        }
        var all = [] as Array<Number>;
        for (var n = 0; n < of; n++) {
            var part = _parts.get(n);
            if (part == null) {
                return null;
            }
            all.addAll(part);
        }
        _parts = {} as Dictionary<Number, Array<Number>>;
        return all;
    }
}

// Lời chào không cần biết kết quả: chưa tới thì lần sau chào lại.
class Quiet extends Communications.ConnectionListener {
    function initialize() {
        ConnectionListener.initialize();
    }

    function onComplete() as Void {
    }

    function onError() as Void {
    }
}

// Phiên dẫn đường dùng chung cho màn mũi tên và trang bản đồ: nhận thông điệp từ điện thoại
// (protocol/messages.md) và giữ trạng thái mới nhất, dù đang mở trang nào.
class Session {
    const STALE_MS = 15000;

    var state as NavState;
    var live as Boolean = false;     // đã nhận thông điệp thật từ điện thoại
    var guiding as Boolean = true;   // đang có chỉ dẫn rẽ (dữ liệu mẫu cũng tính là có)
    var driving as Boolean = false;  // điện thoại đang gửi tốc độ, kể cả khi không đặt điểm đến
    var cameras as Array<Number> = [] as Array<Number>; // lat, lon xen kẽ, độ x 100000
    var route as Array<Number> = [] as Array<Number>;   // hình tuyến: lat, lon xen kẽ, độ x 100000
    private var _routeBox as ChunkBox = new ChunkBox();

    var hasPosition as Boolean = false; // điện thoại (từ 0.5.6) gửi vị trí kèm tốc độ
    var lat as Number = 0;              // 1/100000 độ
    var lon as Number = 0;
    var heading as Number = 0;          // độ, 0 = bắc, theo chiều kim đồng hồ
    var headingKnown as Boolean = false; // chưa rõ hướng thì đừng đẩy xe tới
    var runKmh as Number = 0;           // tốc độ biết gần nhất; mất GPS thì xe đứng ở chỗ đã đẩy tới, không giật lùi
    var positionMs as Number = 0;       // xe ở chỗ đó lúc nào, theo đồng hồ này
    var pieces as Array<RoadPiece?> = [null, null, null] as Array<RoadPiece?>; // 0: gần, mọi đường; 1: rộng; 2: xa, chỉ trục chính
    private var _pieceBoxes as Array<ChunkBox> = [new ChunkBox(), new ChunkBox(), new ChunkBox()] as Array<ChunkBox>;

    var mapRxMs as Number = 0;       // lần cuối nhận camera, tuyến hoặc bản đồ
    var mapOpen as Boolean = false;  // trang bản đồ tự chọn lúc vẽ lại
    private var _lastRxMs as Number = 0;

    function initialize() {
        state = new NavState();
        if (Communications has :registerForPhoneAppMessages) {
            Communications.registerForPhoneAppMessages(method(:onPhone));
            sayHello();
        }
    }

    // Báo điện thoại rằng app đồng hồ đang mở, để điện thoại gửi lại mọi thứ từ đầu. l: vẽ được mấy lớp bản đồ.
    function sayHello() as Void {
        if (System.getDeviceSettings().phoneConnected) {
            Communications.transmit({"k" => "hi", "l" => pieces.size()}, null, new Quiet());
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
        if (k.equals("p") || k.equals("r") || k.equals("b")) {
            mapRxMs = _lastRxMs;
        }
        if (k.equals("c")) {
            var x = data.get("x");
            if (x instanceof String && x.equals("end")) {
                guiding = false;
                state.clearGuidance();
                _routeBox.forget();
                route = [] as Array<Number>;
            } else if (x instanceof String && x.equals("stop")) {
                driving = false;
                hasPosition = false;
                headingKnown = false;
                runKmh = 0;
                pieces = [null, null, null] as Array<RoadPiece?>;
                state.clearSpeed();
            }
        } else if (k.equals("g")) {
            guiding = true;
            state.forgetRemaining();
            state.apply(data);
            if (data.get("kmh") != null) { // điện thoại gộp luôn tốc độ và vị trí vào đây
                driving = true;
                onPosition(data);
            }
        } else if (k.equals("s")) {
            driving = true;
            state.apply(data);
            onPosition(data);
        } else if (k.equals("a")) {
            var p = data.get("p");
            if (p instanceof String) {
                Alerts.enqueue(p);
            }
        } else if (k.equals("p")) {
            var q = data.get("q");
            if (q instanceof Array) {
                cameras = q as Array<Number>;
            }
        } else if (k.equals("r")) {
            var line = _routeBox.add(data);
            if (line != null) {
                route = line;
            }
        } else if (k.equals("b")) {
            onPiece(data);
        }
        if (!mapOpen) {
            WatchUi.requestUpdate();
        }
    }

    private function onPosition(data as Dictionary) as Void {
        if (state.speedKmh >= 0) {
            runKmh = state.speedKmh;
        }
        var y = data.get("y");
        var x = data.get("x");
        var h = data.get("h");
        if (!(y instanceof Number) || !(x instanceof Number)) {
            return;
        }
        lat = y;
        lon = x;
        if (h instanceof Number && h >= 0) { // -1: xe chưa chạy nên chưa rõ hướng
            heading = h;
            headingKnown = true;
        }
        var w = data.get("w");
        positionMs = System.getTimer() - ((w instanceof Number) ? w : 0);
        hasPosition = true;
    }

    private function onPiece(data as Dictionary) as Void {
        var l = data.get("l");
        var y = data.get("y");
        var x = data.get("x");
        if (!(l instanceof Number) || l < 0 || l >= pieces.size() || !(y instanceof Number) || !(x instanceof Number)) {
            return;
        }
        var points = _pieceBoxes[l].add(data);
        if (points != null) {
            var u = data.get("u");
            pieces[l] = new RoadPiece(y, x, points, (u instanceof Number) ? u : 1);
        }
    }

    // Điện thoại vẫn gửi nhưng không có vị trí dùng được (hầm, tắt Vị trí): nó báo bằng kmh = -1.
    function gpsLost() as Boolean {
        return live && driving && state.speedKmh < 0;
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
