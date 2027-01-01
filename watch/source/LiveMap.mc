import Toybox.Application;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.Sensor;
import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

// Trang bản đồ chạy theo xe: app tự vẽ, không dùng bản đồ có sẵn của Garmin (bản đồ đó nạp chậm, có khi
// đứng yên cả chuyến) và không cần GPS của đồng hồ.
//
// Điện thoại gửi vị trí mỗi giây (thông điệp s) và các con đường quanh xe theo từng mảnh (thông điệp b).
// Hướng đang đi luôn quay lên trên, xe ở phần dưới màn hình. Giữa hai vị trí, xe được đẩy tới dọc theo tuyến (Glide).
// Đường và tuyến vẽ sẵn vào một tấm ảnh lớn, mỗi khung hình chỉ xoay và trượt tấm ảnh đó (MapPaint).
class LiveMap extends WatchUi.View {
    const TICK_MS = 100;
    const SLOW_TICKS = 5;                   // việc không gấp thì làm mỗi nửa giây
    const STILL_TICKS = 10;                 // xe đứng yên thì vẽ thưa cho đỡ pin
    const HALF_SIZES_M = [250, 450, 1500, 5000];  // số mét từ tâm ra mép màn, đổi bằng nút Start
    const CAR_Y = 0.68;                     // chỗ đặt xe, tính từ mép trên
    const SLOW_DRAW_MS = 60;                // vẽ lâu hơn chừng này thì bỏ cách nội suy đẹp
    const ARRIVING_MS = 10000;              // vừa nhận dữ liệu bản đồ thì cứ đợi tiếp, chưa phải hỏi lại
    const WALK_KMH = 6;
    const RIDE_KMH = 14;
    const HOLD_MS = 60000;
    const LAYERS = [[0, 1, 2], [0, 1, 2], [1, 0, 2], [2, 1, 0]]; // mỗi mức dùng lớp nào, chưa có thì lớp nào thay
    const SMOOTH_KEY = "smooth";

    var meter as FrameMeter;                // cho trang đo
    var smooth as Boolean = true;           // tắt được ở trang đo, phòng khi đồng hồ vẽ sai
    var paint as MapPaint?;
    const RUN_MS = 5000;                    // như Glide: không đoán chỗ xe xa hơn
    const SOON_MS = 4000;

    private var _session as Session;
    private var _timer as Timer.Timer?;
    private var _zoom as Number = 0;
    private var _glide as Glide;
    private var _rodeMs as Number?;         // lần cuối thấy đang chạy xe
    private var _ticks as Number = 0;
    private var _drawnAt as Number = 0;
    private var _piece as RoadPiece?;
    private var _busy as Boolean = false;   // tấm ảnh sau còn vẽ dở
    private var _fine as Boolean = true;

    // Phép chiếu của lần vẽ này: màn = (east * _a - north * _b + _tx, _ty - east * _b - north * _a)
    private var _a as Float = 1.0;
    private var _b as Float = 0.0;
    private var _w as Number = 454;
    private var _h as Number = 454;

    function initialize(session as Session) {
        View.initialize();
        _session = session;
        _glide = new Glide(session);
        meter = new FrameMeter();
        var v = Application.Storage.getValue(SMOOTH_KEY);
        if (v instanceof Boolean) {
            smooth = v;
        }
    }

    function onShow() as Void {
        _session.mapOpen = true;
        _glide.reset();
        _session.tellPage();
        var t = new Timer.Timer();
        t.start(method(:onTick), TICK_MS, true);
        _timer = t;
    }

    function onHide() as Void {
        _session.mapOpen = false;
        _session.tellPage();
        var t = _timer;
        if (t != null) {
            t.stop();
        }
        _timer = null;
    }

    function onTick() as Void {
        _ticks++;
        if (_ticks % SLOW_TICKS == 0) {
            _session.tick();
            _piece = layer();
            var arriving = _session.hasPosition && _session.mapRxMs != 0 && System.getTimer() - _session.mapRxMs < ARRIVING_MS;
            if (_session.live && !arriving && (!_session.hasPosition || _piece == null || waitingFar())) {
                _session.askAgain(); // chưa đủ dữ liệu để vẽ và cũng không có gì đang tới: nhờ điện thoại gửi lại
            }
        }
        if (!Screen.on()) {
            return;
        }
        var wait = smooth ? 0 : SLOW_TICKS * TICK_MS;
        // Vẽ chậm thì chừa ít nhất chừng ấy thời gian cho việc khác: nhận tin, rung, nút bấm.
        if (2 * meter.lastMs > wait) {
            wait = 2 * meter.lastMs;
        }
        if (System.getTimer() - _drawnAt < wait) {
            return;
        }
        if (_glide.moving || _busy || _ticks % STILL_TICKS == 0) {
            WatchUi.requestUpdate();
        }
    }

    function setSmooth(on as Boolean) as Void {
        smooth = on;
        Application.Storage.setValue(SMOOTH_KEY, on);
        meter.reset();
    }

    function cycleZoom() as Void {
        _zoom = (_zoom + 1) % HALF_SIZES_M.size();
        _session.setZoom(_zoom);
        _piece = layer();
        WatchUi.requestUpdate();
    }

    private function waitingFar() as Boolean {
        return _zoom == 3 && _session.pieces[2] == null && _session.coming[2] == null;
    }

    // Mức càng xa dùng mảnh càng rộng, càng ít đường nhỏ. Mảnh cần dùng chưa tới, hoặc xe sắp chạy ra khỏi nó mà mảnh
    // mới chưa tới, thì dùng tạm mảnh khác. Mảnh mới tới được vài khối thì dùng khi mảnh cũ không còn phủ hết màn,
    // hoặc khi nó đã nhiều đường hơn mảnh cũ.
    private function layer() as RoadPiece? {
        var order = LAYERS[_zoom] as Array<Number>;
        var any = null;
        for (var i = 0; i < order.size(); i++) {
            var p = _session.pieces[order[i]];
            var q = _session.coming[order[i]];
            if (q != null && !covers(q)) {
                q = null;
            }
            if (p != null && covers(p) && (q == null || q.points.size() <= p.points.size())) {
                return p;
            }
            if (q != null) {
                return q;
            }
            if (any == null) {
                any = (p != null) ? p : _session.coming[order[i]];
            }
        }
        return any;
    }

    // Xe nằm dưới giữa màn nên phía trước nhìn xa hơn phía sau: xét theo tâm màn, không theo chỗ xe. Vị trí có khi cả chục
    // giây mới tới một lần, nên tính theo chỗ xe đang ở và vài giây tới: đổi mảnh trước khi hở, không phải sau.
    private function covers(p as RoadPiece) as Boolean {
        var half = HALF_SIZES_M[_zoom] as Number;
        var lead = (CAR_Y * 2 - 1) * half;
        if (_session.headingKnown && _session.runKmh > 0) {
            var ms = System.getTimer() - _session.positionMs;
            lead += _session.runKmh * (((ms > RUN_MS) ? RUN_MS : ms) + SOON_MS) / 3600.0;
        }
        var c = Math.toRadians(_session.heading);
        var n = ((_session.lat - p.lat) * Geometry.M_PER_UNIT + lead * Math.cos(c)).abs();
        var e = ((_session.lon - p.lon) * Geometry.perLon(_session.lat) + lead * Math.sin(c)).abs();
        return ((e > n) ? e : n) + half <= p.radius;
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        var start = System.getTimer();
        _w = dc.getWidth();
        _h = dc.getHeight();
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
        dc.clear();
        if (dc has :setAntiAlias) {
            dc.setAntiAlias(true);
        }
        if (!_session.live) {
            drawHelp(dc); // chưa có gì thật để hiện
            return;
        }
        if (_piece == null) {
            _piece = layer();
        }
        var piece = _piece;
        var note = "";
        if (!_session.hasPosition) {
            drawHelp(dc);
        } else {
            drawMap(dc, piece);
            if (piece == null || waitingFar()) {
                note = "Đang nhận bản đồ";
            }
            if (_session.guiding && _session.gpsLost() && !_session.stale()) {
                note = "Mất GPS"; // không dẫn đường thì dải trên đã nói
            }
        }
        MapFrame.draw(dc, _session, note);
        _drawnAt = System.getTimer();
        meter.frame(start, _drawnAt, _glide.moving);
        if (meter.count >= 20 && meter.average() > SLOW_DRAW_MS) { // một khung chậm lẻ thì bỏ qua
            _fine = false;
        }
    }

    private function drawHelp(dc as Graphics.Dc) as Void {
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        var lines = !_session.connected() ? ["Chưa nối được", "với điện thoại."]
            : (_session.travelling() ? ["Điện thoại", "đang chờ GPS."] : ["Chưa có vị trí.", "Mở gnavigator", "trên điện thoại."]);
        var lineH = dc.getFontHeight(Graphics.FONT_TINY);
        var y = _h * 0.52 - lineH * (lines.size() - 1) / 2;
        for (var i = 0; i < lines.size(); i++) {
            dc.drawText(_w / 2, y + i * lineH, Graphics.FONT_TINY, lines[i],
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        }
    }

    private function drawMap(dc as Graphics.Dc, piece as RoadPiece?) as Void {
        _glide.step(compass());
        var angle = Math.toRadians(_glide.heading);
        var scale = (_w / 2.0 / HALF_SIZES_M[_zoom]).toFloat();
        _a = (Math.cos(angle) * scale).toFloat();
        _b = (Math.sin(angle) * scale).toFloat();
        var s = _session;
        var perLon = Geometry.perLon(s.lat);
        var east = _glide.east;
        var north = _glide.north;

        var p = paint;
        if (smooth && p == null) {
            p = new MapPaint(_w);
            paint = p;
        }
        _busy = smooth && p != null && p.work(_zoom, scale, piece, s.route, s.lat, s.lon, east, north, s.heading, _glide.moving);
        if (smooth && p != null && p.ready()) {
            dc.setClip(0, (_h * MapFrame.TOP).toNumber(), _w, (_h * (MapFrame.BOTTOM - MapFrame.TOP)).toNumber() + 1);
            p.show(dc, s.lat, s.lon, east, north, _a, _b, _w / 2, (_h * CAR_Y).toFloat(), _fine);
            dc.clearClip();
        } else {
            drawDirect(dc, piece, perLon, east, north);
        }
        drawCameras(dc, perLon, east, north);
        drawCar(dc);
    }

    // Không có tấm ảnh vẽ sẵn: vẽ từng nét lên màn, thưa và giật hơn.
    private function drawDirect(dc as Graphics.Dc, piece as RoadPiece?, perLon as Float, east as Float, north as Float) as Void {
        var s = _session;
        var never = System.getTimer() + 2000;
        var cx = _w / 2;
        var cy = (_h * CAR_Y).toFloat();
        if (piece != null) {
            var e = (s.lon - piece.lon) * perLon + east; // xe cách gốc của mảnh
            var n = (s.lat - piece.lat) * Geometry.M_PER_UNIT + north;
            Strokes.roads(dc, piece.points, _zoom, _a * piece.unit, _b * piece.unit, (cx - e * _a + n * _b).toFloat(), (cy + e * _b + n * _a).toFloat(),
                0, _h * MapFrame.TOP, _w, _h * MapFrame.BOTTOM, 0, never);
        }
        Strokes.route(dc, s.route, _zoom, s.lat, s.lon, perLon, _a, _b, cx - east * _a + north * _b, cy + east * _b + north * _a, _w, _h, 0, never);
    }

    // Đang chạy thì theo hướng xe (null). Đứng yên hoặc đi bộ thì theo la bàn đồng hồ, trừ lúc vừa chạy xe xong
    // (dừng đèn đỏ): tay trên lái không chỉ hướng xe.
    private function compass() as Number? {
        var now = System.getTimer();
        var kmh = _session.state.speedKmh;
        if (_session.gpsLost() && _session.headingKnown) {
            return null; // trong hầm dài vẫn đang chạy xe: đừng quay theo cổ tay
        }
        if (kmh >= RIDE_KMH) {
            _rodeMs = now;
        }
        var rode = _rodeMs;
        if (kmh >= WALK_KMH || (rode != null && now - rode < HOLD_MS)) {
            return null;
        }
        var h = Sensor.getInfo().heading;
        return (h == null) ? null : (Math.toDegrees(h).toNumber() + 360) % 360;
    }

    private function screenX(e as Float, n as Float) as Float {
        return _w / 2 + e * _a - n * _b;
    }

    private function screenY(e as Float, n as Float) as Float {
        return _h * CAR_Y - e * _b - n * _a;
    }

    private function drawCameras(dc as Graphics.Dc, perLon as Float, east as Float, north as Float) as Void {
        var q = _session.cameras;
        for (var i = 0; i + 1 < q.size(); i += 2) {
            var e = (q[i + 1] - _session.lon) * perLon - east;
            var n = (q[i] - _session.lat) * Geometry.M_PER_UNIT - north;
            var x = screenX(e, n);
            var y = screenY(e, n);
            if (x > 0 && x < _w && y > 0 && y < _h) {
                if (_zoom == 3) { // nhìn rộng thì các camera nằm sát nhau, dấu to sẽ che hết đường
                    dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
                    dc.fillCircle(x, y, 6);
                    dc.setColor(Graphics.COLOR_YELLOW, Graphics.COLOR_TRANSPARENT);
                    dc.fillCircle(x, y, 4);
                    continue;
                }
                dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
                dc.fillCircle(x, y, 11);
                dc.setColor(Graphics.COLOR_YELLOW, Graphics.COLOR_TRANSPARENT);
                dc.fillCircle(x, y, 9);
                dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
                dc.fillCircle(x, y, 4);
            }
        }
    }

    // Xe: mũi nhọn trắng viền đen, luôn chỉ lên vì bản đồ quay theo hướng đi.
    private function drawCar(dc as Graphics.Dc) as Void {
        var x = _w / 2;
        var y = (_h * CAR_Y).toNumber();
        var s = _w / 454.0;
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
        dc.fillPolygon(shape(x, y, s * 1.35));
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.fillPolygon(shape(x, y, s));
    }

    private function shape(x as Number, y as Number, s as Float) as Array<Graphics.Point2D> {
        return [[x, y - 22 * s], [x + 16 * s, y + 18 * s], [x, y + 9 * s], [x - 16 * s, y + 18 * s]] as Array<Graphics.Point2D>;
    }
}

// Đo độ mượt: mấy khung hình một giây, mỗi khung vẽ mất bao lâu.
class FrameMeter {
    const GAP_MS = 2000;               // xa hơn thế là vừa dừng lại, không phải vẽ chậm

    var lastMs as Number = 0;
    var worstMs as Number = 0;
    var count as Number = 0;
    private var _sum as Number = 0;
    private var _gaps as Number = 0;   // chỉ tính lúc bản đồ đang chạy, đứng yên thì cố ý vẽ thưa
    private var _gapSum as Number = 0;
    private var _before as Number = 0;
    private var _moving as Boolean = false;

    function reset() as Void {
        lastMs = 0;
        worstMs = 0;
        count = 0;
        _sum = 0;
        _gaps = 0;
        _gapSum = 0;
        _moving = false;
    }

    function frame(start as Number, end as Number, moving as Boolean) as Void {
        lastMs = end - start;
        count++;
        _sum += lastMs;
        if (lastMs > worstMs) {
            worstMs = lastMs;
        }
        if (_moving && moving && start - _before < GAP_MS) {
            _gaps++;
            _gapSum += start - _before;
        }
        _before = start;
        _moving = moving;
    }

    function average() as Number {
        return (count == 0) ? 0 : _sum / count;
    }

    // 0: chưa chạy lần nào để đo.
    function perSecond() as Float {
        return (_gapSum == 0) ? 0.0 : _gaps * 1000.0 / _gapSum;
    }
}

// Xuống, Lên, Back: màn mũi tên. Start: đổi mức phóng. Giữ Lên: trang đo.
class LiveMapDelegate extends WatchUi.BehaviorDelegate {
    private var _view as LiveMap;

    function initialize(view as LiveMap) {
        BehaviorDelegate.initialize();
        _view = view;
    }

    function onNextPage() as Boolean {
        Pages.showNav();
        return true;
    }

    function onPreviousPage() as Boolean {
        Pages.showNav();
        return true;
    }

    function onBack() as Boolean {
        Pages.showNav();
        return true;
    }

    function onMenu() as Boolean {
        Pages.showMeasure();
        return true;
    }

    // Bắt phím chứ không dùng onSelect: chạm màn cũng gọi onSelect, mà tay áo hay giọt mưa chạm là đổi mức nhìn.
    function onKey(event as WatchUi.KeyEvent) as Boolean {
        if (event.getKey() != WatchUi.KEY_ENTER) {
            return false;
        }
        _view.cycleZoom();
        return true;
    }
}
