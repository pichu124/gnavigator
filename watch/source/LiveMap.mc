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
// Hướng đang đi luôn quay lên trên, xe ở phần dưới màn hình. Giữa hai vị trí, xe được đẩy tới theo tốc độ
// và hướng vừa biết nên bản đồ trôi đều.
class LiveMap extends WatchUi.View {
    const TICK_MS = 500;
    const HALF_SIZES_M = [250, 450, 1500, 5000];  // số mét từ tâm ra mép màn, đổi bằng nút Start
    const CAR_Y = 0.68;                     // chỗ đặt xe, tính từ mép trên
    const MAX_AHEAD_MS = 5000;              // không đoán xa hơn, lỡ xe đã dừng
    const SLOW_DRAW_MS = 200;               // vẽ lâu hơn chừng này thì vẽ thưa lại một nửa
    const ARRIVING_MS = 10000;              // vừa nhận dữ liệu bản đồ thì cứ đợi tiếp, chưa phải hỏi lại
    const WALK_KMH = 6;
    const RIDE_KMH = 14;
    const HOLD_MS = 60000;
    const M_PER_UNIT = 1.1132;              // 1/100000 độ vĩ bằng bấy nhiêu mét
    const ROUTE_COLOR = 0x2E8BFF;
    // Theo cấp đường: 0 cao tốc và quốc lộ, 1 đường chính, 2–3 nhỏ dần, 4 phố, 5 ngõ.
    const COLORS = [0xF0A830, 0xD9C36A, 0xB4B8BE, 0x9298A0, 0x7C838F, 0x5C636E];
    const WIDTHS = [[13, 11, 9, 7, 5, 3], [10, 8, 7, 5, 3, 2], [7, 5, 4, 2, 1, 1], [5, 4, 3, 2, 1, 1]];
    const LAYERS = [[0, 1, 2], [0, 1, 2], [1, 0, 2], [2, 1, 0]]; // mỗi mức dùng lớp nào, chưa có thì lớp nào thay

    private var _session as Session;
    private var _timer as Timer.Timer?;
    private var _zoom as Number = 0;
    private var _heading as Float = 0.0;    // hướng đang vẽ, quay dần tới hướng thật
    private var _rodeMs as Number?;         // lần cuối thấy đang chạy xe
    private var _drawMs as Number = 0;      // lần vẽ vừa rồi mất bao lâu
    private var _skip as Boolean = false;

    // Phép chiếu của lần vẽ này: màn = (east * _a - north * _b + _tx, _ty - east * _b - north * _a)
    private var _a as Float = 1.0;
    private var _b as Float = 0.0;
    private var _w as Number = 454;
    private var _h as Number = 454;

    function initialize(session as Session) {
        View.initialize();
        _session = session;
    }

    function onShow() as Void {
        _session.mapOpen = true;
        _heading = _session.heading.toFloat();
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
        _session.tick();
        var arriving = _session.hasPosition && _session.mapRxMs != 0 && System.getTimer() - _session.mapRxMs < ARRIVING_MS;
        if (_session.live && !arriving && (!_session.hasPosition || layer() == null || waitingFar())) {
            _session.askAgain(); // chưa đủ dữ liệu để vẽ và cũng không có gì đang tới: nhờ điện thoại gửi lại
        }
        if (!Screen.on()) {
            return;
        }
        _skip = !_skip && _drawMs > SLOW_DRAW_MS;
        if (_skip) {
            return;
        }
        WatchUi.requestUpdate();
    }

    function cycleZoom() as Void {
        _zoom = (_zoom + 1) % HALF_SIZES_M.size();
        WatchUi.requestUpdate();
    }

    private function waitingFar() as Boolean {
        return _zoom == 3 && _session.pieces[2] == null;
    }

    // Mức càng xa dùng mảnh càng rộng, càng ít đường nhỏ. Mảnh cần dùng chưa tới, hoặc xe sắp chạy ra khỏi nó mà mảnh
    // mới chưa tới, thì dùng tạm mảnh khác.
    private function layer() as RoadPiece? {
        var order = LAYERS[_zoom] as Array<Number>;
        var any = null;
        for (var i = 0; i < order.size(); i++) {
            var p = _session.pieces[order[i]];
            if (p != null && covers(p)) {
                return p;
            }
            if (any == null) {
                any = p;
            }
        }
        return any;
    }

    private function covers(p as RoadPiece) as Boolean {
        var n = ((_session.lat - p.lat) * M_PER_UNIT).abs();
        var e = ((_session.lon - p.lon) * M_PER_UNIT * Math.cos(Math.toRadians(_session.lat / 100000.0))).abs();
        return ((e > n) ? e : n) + (HALF_SIZES_M[_zoom] as Number) <= p.radius;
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
        var piece = layer();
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
        _drawMs = System.getTimer() - start;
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
        turnToward(facing());
        var angle = Math.toRadians(_heading);
        var scale = _w / 2.0 / HALF_SIZES_M[_zoom];
        _a = (Math.cos(angle) * scale).toFloat();
        _b = (Math.sin(angle) * scale).toFloat();

        // Xe đã đi thêm bao nhiêu mét kể từ vị trí vừa nhận.
        var ahead = System.getTimer() - _session.positionMs;
        if (ahead > MAX_AHEAD_MS) {
            ahead = MAX_AHEAD_MS;
        }
        var run = (_session.headingKnown && _session.runKmh > 0) ? _session.runKmh * ahead / 3600.0 : 0.0;
        var course = Math.toRadians(_session.heading);
        var east = (run * Math.sin(course)).toFloat();
        var north = (run * Math.cos(course)).toFloat();
        var perLon = (M_PER_UNIT * Math.cos(Math.toRadians(_session.lat / 100000.0))).toFloat();

        if (piece != null) {
            drawRoads(dc, piece, (_session.lon - piece.lon) * perLon + east, (_session.lat - piece.lat) * M_PER_UNIT + north);
        }
        drawRoute(dc, perLon, east, north);
        drawCameras(dc, perLon, east, north);
        drawCar(dc);
    }

    // Đang chạy thì theo hướng xe. Đứng yên hoặc đi bộ thì theo la bàn đồng hồ, trừ lúc vừa chạy xe xong
    // (dừng đèn đỏ): tay trên lái không chỉ hướng xe.
    private function facing() as Number {
        var now = System.getTimer();
        var kmh = _session.state.speedKmh;
        if (_session.gpsLost() && _session.headingKnown) {
            return _session.heading; // trong hầm dài vẫn đang chạy xe: đừng quay theo cổ tay
        }
        if (kmh >= RIDE_KMH) {
            _rodeMs = now;
        }
        var rode = _rodeMs;
        if (kmh >= WALK_KMH || (rode != null && now - rode < HOLD_MS)) {
            return _session.heading;
        }
        var h = Sensor.getInfo().heading;
        return (h == null) ? _session.heading : (Math.toDegrees(h).toNumber() + 360) % 360;
    }

    // Quay dần để khúc cua không giật; lệch quá nhiều (vừa quay đầu) thì quay luôn.
    private function turnToward(target as Number) as Void {
        var d = target - _heading;
        while (d > 180) {
            d -= 360;
        }
        while (d < -180) {
            d += 360;
        }
        _heading += (d > 120 || d < -120) ? d : d * 0.6;
    }

    // (carE, carN): vị trí xe tính bằng mét so với gốc của mảnh. Mỗi số là một điểm, xem protocol/messages.md.
    private function drawRoads(dc as Graphics.Dc, piece as RoadPiece, carE as Float, carN as Float) as Void {
        var q = piece.points;
        var widths = WIDTHS[_zoom] as Array<Number>;
        var a = _a * piece.unit; // từ đơn vị của mảnh ra điểm ảnh
        var b = _b * piece.unit;
        var tx = _w / 2 - carE * _a + carN * _b;
        var ty = _h * CAR_Y + carE * _b + carN * _a;
        var left = 0;
        var top = _h * MapFrame.TOP;
        var right = _w;
        var bottom = _h * MapFrame.BOTTOM;
        var kind = -1;
        var joint = 0;          // bán kính chấm tròn che khe hở ở chỗ gấp khúc của nét dày
        var px = 0.0;
        var py = 0.0;
        for (var i = 0; i < q.size(); i++) {
            var v = q[i];
            var e = (v & 0x1FFF) - 4096;
            var n = ((v >> 13) & 0x1FFF) - 4096;
            var x = e * a - n * b + tx;
            var y = ty - e * b - n * a;
            if ((v & 0x20000000) != 0) {
                var k = (v >> 26) & 7;
                if (k != kind && k < COLORS.size()) {
                    kind = k;
                    var width = widths[k];
                    joint = (width >= 7) ? width / 2 : 0;
                    dc.setPenWidth(width);
                    dc.setColor(COLORS[k] as Number, Graphics.COLOR_TRANSPARENT);
                }
            } else if (!((x < left && px < left) || (x > right && px > right) || (y < top && py < top) || (y > bottom && py > bottom))) {
                dc.drawLine(px, py, x, y);
                if (joint > 0) {
                    dc.fillCircle(x, y, joint);
                }
            }
            px = x;
            py = y;
        }
        dc.setPenWidth(1);
    }

    private function screenX(e as Float, n as Float) as Float {
        return _w / 2 + e * _a - n * _b;
    }

    private function screenY(e as Float, n as Float) as Float {
        return _h * CAR_Y - e * _b - n * _a;
    }

    // Tuyến tự tính, hoặc khúc qua góc rẽ sắp tới khi Google Maps dẫn.
    private function drawRoute(dc as Graphics.Dc, perLon as Float, east as Float, north as Float) as Void {
        var r = _session.route;
        dc.setPenWidth((_zoom >= 2) ? 7 : 10);
        dc.setColor(ROUTE_COLOR, Graphics.COLOR_TRANSPARENT);
        var px = 0.0;
        var py = 0.0;
        for (var i = 0; i + 1 < r.size(); i += 2) {
            var e = (r[i + 1] - _session.lon) * perLon - east;
            var n = (r[i] - _session.lat) * M_PER_UNIT - north;
            var x = screenX(e, n);
            var y = screenY(e, n);
            if (i > 0 && !((x < 0 && px < 0) || (x > _w && px > _w) || (y < 0 && py < 0) || (y > _h && py > _h))) {
                dc.drawLine(px, py, x, y);
                dc.fillCircle(x, y, (_zoom >= 2) ? 3 : 5);
            }
            px = x;
            py = y;
        }
        dc.setPenWidth(1);
    }

    private function drawCameras(dc as Graphics.Dc, perLon as Float, east as Float, north as Float) as Void {
        var q = _session.cameras;
        for (var i = 0; i + 1 < q.size(); i += 2) {
            var e = (q[i + 1] - _session.lon) * perLon - east;
            var n = (q[i] - _session.lat) * M_PER_UNIT - north;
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

// Xuống, Lên, Back: màn mũi tên. Start: đổi mức phóng.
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

    // Bắt phím chứ không dùng onSelect: chạm màn cũng gọi onSelect, mà tay áo hay giọt mưa chạm là đổi mức nhìn.
    function onKey(event as WatchUi.KeyEvent) as Boolean {
        if (event.getKey() != WatchUi.KEY_ENTER) {
            return false;
        }
        _view.cycleZoom();
        return true;
    }
}
