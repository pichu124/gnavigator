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
    var radius as Number = 0; // mảnh trải ra mấy mét mỗi phía

    // half: điện thoại mới nói rõ mảnh trải ra mấy mét; tính theo điểm thì mảnh thưa bị tưởng là hẹp.
    function initialize(la as Number, lo as Number, q as Array<Number>, u as Number, half as Number?) {
        lat = la;
        lon = lo;
        points = q;
        unit = u;
        if (half != null) {
            radius = half;
            return;
        }
        for (var i = 0; i < q.size(); i++) {
            var e = ((q[i] & 0x1FFF) - 4096).abs();
            var n = (((q[i] >> 13) & 0x1FFF) - 4096).abs();
            radius = (e > radius) ? e : radius;
            radius = (n > radius) ? n : radius;
        }
        radius *= u;
    }
}

// Gom các khối của một hình (tuyến, mảnh bản đồ); đủ khối cùng số hiệu mới dùng được.
class ChunkBox {
    const MAX_CHUNKS = 100; // nhiều hơn là tin hỏng

    private var _id as Number = -1;
    private var _of as Number = 0;
    private var _parts as Dictionary<Number, Array<Number>> = {} as Dictionary<Number, Array<Number>>;

    function initialize() {
    }

    function forget() as Void {
        _id = -1;
    }

    // Cất khối vừa tới; false: tin hỏng.
    function put(data as Dictionary) as Boolean {
        var id = data.get("id");
        var i = data.get("i");
        var of = data.get("of");
        var q = data.get("q");
        if (!(id instanceof Number) || !(i instanceof Number) || !(of instanceof Number) || !(q instanceof Array)) {
            return false;
        }
        if (i < 0 || i >= of || of > MAX_CHUNKS) {
            return false;
        }
        if (id != _id || of != _of) {
            _id = id;
            _of = of;
            _parts = {} as Dictionary<Number, Array<Number>>;
        }
        _parts.put(i, q as Array<Number>);
        return true;
    }

    // Các khối đã tới, khối đầu đặt sau cùng: nó giữ đường lớn nên phải đè lên. Chỉ dùng khi khối nào cũng vẽ riêng được.
    function soFar() as Array<Number> {
        var all = [] as Array<Number>;
        for (var n = _of - 1; n >= 0; n--) {
            var part = _parts.get(n);
            if (part != null) {
                all.addAll(part);
            }
        }
        return all;
    }

    function hasFirst() as Boolean {
        return _parts.hasKey(0);
    }

    function full() as Boolean {
        return _parts.size() >= _of;
    }

    // Trả về toàn bộ hình khi khối cuối cùng tới, còn lại trả về null.
    function add(data as Dictionary) as Array<Number>? {
        if (!put(data) || !full()) {
            return null;
        }
        var all = [] as Array<Number>;
        for (var n = 0; n < _of; n++) {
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

// Kết quả gửi lời chào: hỏng thì phải chào lại, vì chưa nghe chào thì điện thoại không gửi lại từ đầu.
class HelloResult extends Communications.ConnectionListener {
    private var _session as Session;

    function initialize(session as Session) {
        ConnectionListener.initialize();
        _session = session;
    }

    function onComplete() as Void {
        _session.greeted = true;
    }

    function onError() as Void {
        _session.greeted = false;
    }
}

// Báo trang bản đồ mở hay đóng mà hỏng thì gửi lại, nếu không điện thoại dành đường truyền cho nhầm thứ.
class PageResult extends Communications.ConnectionListener {
    private var _session as Session;

    function initialize(session as Session) {
        ConnectionListener.initialize();
        _session = session;
    }

    function onComplete() as Void {
    }

    function onError() as Void {
        _session.pageTold = false;
    }
}

// Tin không cần biết kết quả.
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
    const MAILBOX_MS = 1500;      // tin chờ sẵn trong hộp thư lúc mở app đều là tin cũ
    const HELLO_MIN_MS = 5000;
    const HELLO_MAX_MS = 60000;
    const STEP_AHEAD_MS = 12000;  // tự trừ số mét tới chỗ rẽ lâu nhất chừng này kể từ tin gần nhất
    const NEAR_M = 50;            // mốc rung sát chỗ rẽ, như trên điện thoại (TurnAlerts.kt)
    const NEAR_S = 4.5;
    const SAME_BUZZ_MS = 10000;
    const NEW_STEP_JUMP_M = 80;
    const NEW_STEP_M = 40;
    const OLD_NUMBER_MS = 6000;   // số mét cũ hơn thế thì lần rung chỉ là đoán
    const WRONG_BY_M = 20;
    const STOPPED_KMH = 2;
    const LONG_SILENCE_MS = 25000; // im chừng này mới rung báo, vì đường truyền chậm có lúc im hơn 15 giây
    const CUT_AGAIN_MS = 60000;
    const PHONE_FIRST_MS = 5000;
    const ZOOM_WAIT_MS = 1500;    // bấm đổi mức nhìn liên tục thì chỉ báo mức cuối
    const IDLE_EXIT_MS = 300000;
    const DEAD_EXIT_MS = 2700000; // im 45 phút giữa chuyến: điện thoại hết pin hoặc đã để lại xe

    var state as NavState;
    var live as Boolean = false;     // đã nhận thông điệp thật từ điện thoại
    var demo as Boolean = false;     // đang xem dữ liệu mẫu, chỉ khi người dùng bấm nút
    var greeted as Boolean = false;  // điện thoại đã nhận lời chào
    var pageTold as Boolean = true;  // điện thoại đã biết trang bản đồ đang mở hay đóng
    var guiding as Boolean = false;  // đang có chỉ dẫn rẽ (dữ liệu mẫu cũng tính là có)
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
    var coming as Array<RoadPiece?> = [null, null, null] as Array<RoadPiece?>; // mảnh mới của mỗi lớp, mới có vài khối
    private var _pieceBoxes as Array<ChunkBox> = [new ChunkBox(), new ChunkBox(), new ChunkBox()] as Array<ChunkBox>;

    var mapRxMs as Number = 0;       // lần cuối nhận camera, tuyến hoặc bản đồ
    var speedTest as SpeedTest?;     // trang đo đang mở
    var mapOpen as Boolean = false;  // trang bản đồ tự chọn lúc vẽ lại
    private var _zoom as Number = 0; // mức nhìn của trang bản đồ
    private var _zoomMs as Number?;
    private var _lastRxMs as Number = 0;
    private var _startMs as Number;
    private var _helloMs as Number = 0;
    private var _helloWait as Number = HELLO_MIN_MS;
    private var _wasConnected as Boolean = false;

    // Số mét tới chỗ rẽ giữa hai tin: trừ dần theo tốc độ, vì tin có khi vài giây mới tới một lần.
    private var _stepRun as Float = 0.0; // đã đi thêm từ lúc nhận số mét
    private var _stepMs as Number = 0;   // đã tính quãng đi tới lúc nào
    private var _stepLeftMs as Number = 0;
    private var _nearDone as Boolean = false; // đã rung sát cho bước này
    private var _buzzCode as String = "";     // rung sát gần nhất, để tin rung của điện thoại tới sau không rung lại
    private var _buzzMs as Number = 0;
    private var _toldCut as Boolean = false;
    private var _cutMs as Number?;
    private var _byPhone as Boolean = false;  // rung gần nhất là theo lệnh điện thoại
    private var _stepNo as Number = -1;       // số của bước đang hiện
    private var _doneNo as Number = -1;       // số của chỗ rẽ đã rung sát
    private var _doneNo2 as Number = -1;      // chỗ rung ngay trước đó: GPS nhiễu làm bước nhảy tới rồi lùi
    private var _guessed as Boolean = false;  // lần rung đó đoán theo tốc độ cũ, lúc mất GPS
    private var _stepCode as String = "";     // bước thật gần nhất, không kể lúc lệch tuyến
    private var _stepRoad as String = "";

    function initialize() {
        state = new NavState();
        _startMs = System.getTimer();
        _lastRxMs = _startMs;
        if (Communications has :registerForPhoneAppMessages) {
            Communications.registerForPhoneAppMessages(method(:onPhone));
            sayHello();
        }
    }

    // Báo điện thoại rằng app đồng hồ đang mở, để điện thoại gửi lại mọi thứ từ đầu.
    // l: vẽ được mấy lớp bản đồ; x: vẽ được lối ra của vòng xuyến; m: trang bản đồ đang mở; z: mức nhìn.
    function sayHello() as Void {
        _helloMs = System.getTimer();
        if (connected()) {
            Communications.transmit({"k" => "hi", "l" => pieces.size(), "x" => 1, "m" => mapOpen ? 1 : 0, "z" => _zoom}, null, new HelloResult(self));
        }
    }

    // Còn thiếu gì đó: chào lại, mỗi lần thưa hơn, vì mỗi lời chào làm điện thoại gửi lại tất cả.
    function askAgain() as Void {
        if (System.getTimer() - _helloMs < _helloWait) {
            return;
        }
        _helloWait = (_helloWait * 2 > HELLO_MAX_MS) ? HELLO_MAX_MS : _helloWait * 2;
        sayHello();
    }

    // Mức nhìn vừa đổi: điện thoại dồn đường truyền cho lớp bản đồ của mức đó. tick sẽ báo.
    function setZoom(zoom as Number) as Void {
        _zoom = zoom;
        _zoomMs = System.getTimer();
        pageTold = false;
    }

    // Trang bản đồ có đang mở không, ở mức nhìn nào: đóng thì điện thoại nhường đường truyền cho chỉ dẫn rẽ.
    function tellPage() as Void {
        if (live && connected()) {
            pageTold = true;
            Communications.transmit({"k" => "pg", "m" => mapOpen ? 1 : 0, "z" => _zoom}, null, new PageResult(self));
        }
    }

    // App sắp thoát: từ đây không rung được nữa, để điện thoại nói ra.
    function sayBye() as Void {
        if (connected()) {
            Communications.transmit({"k" => "bye"}, null, new Quiet());
        }
    }

    function connected() as Boolean {
        return System.getDeviceSettings().phoneConnected;
    }

    function travelling() as Boolean {
        return live && (guiding || driving);
    }

    // Gọi đều từ trang đang mở.
    function tick() as Void {
        var now = System.getTimer();
        var c = connected();
        if (c && !_wasConnected) {
            _helloWait = HELLO_MIN_MS;
            if (now - _helloMs > 1000) {
                sayHello();
            }
        } else if (c && (!live || !greeted)) {
            askAgain();
        }
        _wasConnected = c;
        var zoomed = _zoomMs;
        if (!pageTold && (zoomed == null || now - zoomed >= ZOOM_WAIT_MS)) {
            _zoomMs = null;
            tellPage();
        }
        buzzNear(now);
        if (!stale()) {
            _toldCut = false;
        } else if (!_toldCut && (!c || now - _lastRxMs > LONG_SILENCE_MS)) {
            _toldCut = true;
            var cut = _cutMs;
            if (cut == null || now - cut > CUT_AGAIN_MS) { // kết nối chập chờn thì đừng rung liên tục
                _cutMs = now;
                Alerts.enqueue("X");
            }
        }
        // Mở từ danh sách hoạt động thì hệ thống không tự đóng app: xong chuyến mà quên thoát sẽ hao pin cả buổi.
        var longest = (travelling() || demo) ? DEAD_EXIT_MS : IDLE_EXIT_MS;
        if (now - _lastRxMs > longest && now - _startMs > longest) {
            System.exit();
        }
    }

    // Người dùng vừa bấm nút: chưa bỏ quên.
    function touched() as Void {
        _startMs = System.getTimer() - MAILBOX_MS;
    }

    // Số mét tới chỗ rẽ lúc này; -1: đang tới, hoặc chưa có bước nào.
    function stepNow() as Number {
        if (state.stepM < 0 || demo) {
            return state.stepM;
        }
        var left = state.stepM - (_stepRun + runSince(System.getTimer())).toNumber();
        return (left < 5) ? -1 : left;
    }

    private function runSince(now as Number) as Float {
        var ms = now - _stepMs;
        if (ms > _stepLeftMs) {
            ms = _stepLeftMs;
        }
        return (ms > 0) ? runKmh * ms / 3600.0 : 0.0;
    }

    // Tốc độ sắp đổi: chốt quãng đã đi theo tốc độ cũ.
    private function settleRun(now as Number) as Void {
        _stepRun += runSince(now);
        _stepLeftMs -= now - _stepMs;
        if (_stepLeftMs < 0) {
            _stepLeftMs = 0;
        }
        _stepMs = now;
    }

    // Rung sát chỗ rẽ do đồng hồ tự tính: tin rung từ điện thoại phải xếp hàng, hay tới sau khi đã qua chỗ rẽ.
    private function buzzNear(now as Number) as Void {
        if (now - _startMs < MAILBOX_MS || !live || !guiding || _nearDone || state.noStep() || !alerted(state.maneuver)) {
            return;
        }
        // Đứng đèn đỏ, GPS nhiễu: chỉ dẫn có thể nhảy sang chỗ rẽ sau dù chưa qua chỗ này. Xe chạy rồi mới rung.
        if (state.speedKmh >= 0 && state.speedKmh <= STOPPED_KMH && !state.maneuver.equals("D")) {
            return;
        }
        var left = stepNow();
        if (left > NEAR_M && left > runKmh / 3.6 * NEAR_S) {
            return;
        }
        _nearDone = true;
        if (state.stepNo >= 0) {
            setDone(state.stepNo);
            _guessed = gpsLost() || now - _stepMs > OLD_NUMBER_MS;
        } else if (_byPhone && state.maneuver.equals(_buzzCode) && now - _buzzMs < PHONE_FIRST_MS) {
            return; // điện thoại đã báo trước cả khi chỉ dẫn của bước này tới
        }
        _byPhone = false;
        _buzzCode = state.maneuver;
        _buzzMs = now;
        Alerts.enqueue(state.maneuver);
    }

    private function setDone(no as Number) as Void {
        if (no != _doneNo) {
            _doneNo2 = _doneNo;
            _doneNo = no;
        }
    }

    // Lần rung theo số đoán có sớm quá không: tính ngược từ số mét mới đo, theo tốc độ thật.
    private function buzzedEarly(data as Dictionary, before as Number, now as Number) as Boolean {
        var kmh = data.get("kmh");
        if (!(kmh instanceof Number) || kmh < 0) {
            return state.stepM > before + WRONG_BY_M;
        }
        var w = data.get("w");
        var ms = now - _buzzMs - ((w instanceof Number && w > 0) ? w : 0);
        var then = state.stepM + ((ms > 0) ? kmh * ms / 3600.0 : 0.0);
        var near = kmh / 3.6 * NEAR_S;
        return state.stepM >= 10 && then > ((near > NEAR_M) ? near : NEAR_M) + WRONG_BY_M;
    }

    private function alerted(code as String) as Boolean {
        return !(code.equals("S") || code.equals("M") || code.equals("C"));
    }

    // Lệnh rung từ điện thoại. t = 1: báo sát chỗ rẽ; 0: báo sớm; -1: camera, tốc độ, hoặc app điện thoại cũ.
    private function onAlert(code as String, t as Number, st as Number, now as Number) as Void {
        if (now - _startMs < MAILBOX_MS) {
            return;
        }
        var turn = Alerts.isTurn(code);
        if (turn && st >= 0) { // biết rõ là chỗ rẽ nào
            if (st < _stepNo || st == _doneNo2 || (st == _doneNo && !_guessed)) { // đã qua, hoặc đã rung
                return;
            }
            if (t == 1) {
                setDone(st);
                _guessed = false;
                if (st == _stepNo) {
                    _nearDone = true;
                }
            }
            Alerts.enqueue(code);
            return;
        }
        if (turn && code.equals(_buzzCode) && now - _buzzMs < SAME_BUZZ_MS) {
            return; // đồng hồ vừa tự rung cho chỗ rẽ này
        }
        if (turn && t == 1) {
            _buzzCode = code;
            _buzzMs = now;
            _byPhone = true;
            // Tin rung có thể tới trước chỉ dẫn của bước mới: chỉ tính cho bước đang hiện khi đúng là nó.
            if (code.equals(state.maneuver) && stepNow() <= NEAR_M * 3) {
                _nearDone = true;
            }
        }
        Alerts.enqueue(code);
    }

    private function onGuidance(data as Dictionary, now as Number) as Void {
        var before = guiding ? stepNow() : -1;
        var oldM = state.stepM;
        guiding = true;
        state.forgetRemaining();
        state.apply(data);
        var same = true;
        if (!state.noStep()) {
            var no = state.stepNo;
            var newKey = (no >= 0) ? no != _stepNo : !_stepCode.equals(state.maneuver) || !_stepRoad.equals(state.road);
            same = !newKey && state.stepM == oldM;
            if (no >= 0) {
                // Rung theo số đoán mà số mới đo cho thấy lúc đó còn xa hơn hẳn: tới nơi phải rung lại.
                // Còn không sớm quá thì coi như đã rung đúng, tin rung của điện thoại tới sau không rung lại.
                if (no == _doneNo && _guessed && !same && data.get("kmh") != -1) {
                    _guessed = false;
                    if (buzzedEarly(data, before, now)) {
                        _doneNo = -1;
                    }
                }
                _nearDone = no == _doneNo || no == _doneNo2;
            } else if (newKey || (!same && state.stepM > ((before < 10) ? NEW_STEP_M : before + NEW_STEP_JUMP_M))) {
                // Hai chỗ rẽ sát nhau cùng kiểu, cùng tên: vừa hết chỗ trước mà số mét lại tăng là chỗ mới.
                _nearDone = false;
            }
            _stepNo = no;
            _stepCode = state.maneuver;
            _stepRoad = state.road;
        }
        // Mất GPS thì điện thoại nhắc lại đúng số cũ: không phải số mới đo, đừng đếm lại từ đầu.
        var repeated = same && gpsLost() && data.get("kmh") == null;
        if (data.get("kmh") != null) { // điện thoại gộp luôn tốc độ và vị trí vào đây
            driving = true;
            onPosition(data);
        }
        var w = data.get("w");
        if (repeated) {
            return;
        }
        _stepRun = 0.0;
        _stepMs = now - ((w instanceof Number && w > 0) ? w : 0);
        _stepLeftMs = STEP_AHEAD_MS;
        buzzNear(now);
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
        if (k.equals("t")) { // trả lời cho trang đo, không phải tin của chuyến đi
            var test = speedTest;
            if (test != null) {
                test.onReply(data);
            }
            return;
        }
        if (!live) {
            live = true;
            demo = false;
            guiding = false;
            state = new NavState();
            tellPage();
        }
        var now = System.getTimer();
        _lastRxMs = now;
        if (k.equals("p") || k.equals("r") || k.equals("b")) {
            mapRxMs = _lastRxMs;
        }
        if (k.equals("c")) {
            var x = data.get("x");
            if (x instanceof String && x.equals("end")) {
                guiding = false;
                _stepCode = "";
                state.clearGuidance();
                _routeBox.forget();
                route = [] as Array<Number>;
            } else if (x instanceof String && x.equals("stop")) {
                driving = false;
                hasPosition = false;
                headingKnown = false;
                runKmh = 0;
                pieces = [null, null, null] as Array<RoadPiece?>;
                coming = [null, null, null] as Array<RoadPiece?>;
                state.clearSpeed();
            }
        } else if (k.equals("g")) {
            onGuidance(data, now);
        } else if (k.equals("s")) {
            driving = true;
            state.apply(data);
            onPosition(data);
        } else if (k.equals("a")) {
            var p = data.get("p");
            if (p instanceof String) {
                var t = data.get("t");
                var st = data.get("st");
                onAlert(p, (t instanceof Number) ? t : -1, (st instanceof Number) ? st : -1, now);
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
        if (!mapOpen && Screen.on()) {
            WatchUi.requestUpdate();
        }
    }

    private function onPosition(data as Dictionary) as Void {
        settleRun(System.getTimer());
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
        var u = data.get("u");
        var unit = (u instanceof Number) ? u : 1;
        var box = _pieceBoxes[l];
        var r = data.get("r");
        if (r instanceof Number) { // khối nào cũng vẽ riêng được, khối đầu đáng nhất: dùng ngay, không đợi đủ
            if (box.put(data)) {
                var piece = new RoadPiece(y, x, box.soFar(), unit, r);
                coming[l] = (box.full() || !box.hasFirst()) ? null : piece; // thiếu khối đầu là thiếu đường lớn
                if (box.full()) {
                    pieces[l] = piece;
                }
            }
            return;
        }
        var points = box.add(data);
        if (points != null) {
            pieces[l] = new RoadPiece(y, x, points, unit, null);
            coming[l] = null;
        }
    }

    // Điện thoại vẫn gửi nhưng không có vị trí dùng được (hầm, tắt Vị trí): nó báo bằng kmh = -1.
    function gpsLost() as Boolean {
        return live && driving && state.speedKmh < 0;
    }

    // Đang đi mà không nghe được điện thoại: số mét, camera, tốc độ trên màn đều là số cũ.
    function stale() as Boolean {
        return travelling() && (!connected() || System.getTimer() - _lastRxMs > STALE_MS);
    }

    // Đang vượt tốc độ, theo số còn tin được.
    function over() as Boolean {
        return state.over && !stale();
    }
}

// Màn hình tắt thì khỏi vẽ.
module Screen {
    function on() as Boolean {
        return !(System has :getDisplayMode) || System.getDisplayMode() != System.DISPLAY_MODE_OFF;
    }
}
