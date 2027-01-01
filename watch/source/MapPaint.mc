import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.System;

// Một tấm ảnh bản đồ lớn hơn màn, hướng bắc lên trên, vẽ sẵn để mỗi khung hình chỉ phải xoay và trượt nó.
class MapSheet {
    var bitmap as Graphics.BufferedBitmap;
    var half as Number;                // nửa cạnh, điểm ảnh
    var lat as Number = 0;             // tâm tấm ảnh, 1/100000 độ
    var lon as Number = 0;
    var perLon as Float = 1.0;         // một đơn vị kinh độ bằng mấy mét ở đây
    var zoom as Number = -1;           // -1: chưa vẽ gì
    var scale as Float = 1.0;          // điểm ảnh trên một mét
    var piece as RoadPiece?;
    var route as Array<Number>?;

    function initialize(b as Graphics.BufferedBitmap, h as Number) {
        bitmap = b;
        half = h;
    }
}

// Hai tấm ảnh bản đồ thay phiên nhau: một tấm đang hiện, một tấm đang vẽ dở. Mỗi khung hình chỉ vẽ thêm một ít rồi đổi
// tấm khi xong, nên bản đồ không khựng lại lúc phải vẽ vùng mới.
class MapPaint {
    const SIZES = [800, 720, 640];     // thử từ lớn xuống, tuỳ đồng hồ còn bộ nhớ hình không
    const SEEN_PX = 284;               // chỗ xa xe nhất còn thấy trên màn 454 điểm
    const BUDGET_MS = 35;

    var size as Number = 0;            // 0: không tạo được, phải vẽ thẳng lên màn
    var buildMs as Number = 0;         // tấm gần nhất tốn bao nhiêu thời gian vẽ, cho trang đo
    private var _front as MapSheet?;
    private var _back as MapSheet?;
    private var _building as Boolean = false;
    private var _at as Number = 0;     // đã vẽ tới số thứ mấy
    private var _roadsDone as Boolean = false;
    private var _spent as Number = 0;
    private var _seen as Number = 284;

    function initialize(screenW as Number) {
        if (!(Graphics has :createBufferedBitmap) || !(Graphics has :AffineTransform)) {
            return;
        }
        _seen = SEEN_PX * screenW / 454;
        for (var i = 0; i < SIZES.size() && size == 0; i++) {
            var px = (SIZES[i] as Number) * screenW / 454;
            var a = make(px);
            var b = (a == null) ? null : make(px);
            if (a != null && b != null) {
                _front = a;
                _back = b;
                size = px;
            }
            a = null; // trả bộ nhớ trước khi thử cỡ nhỏ hơn
            b = null;
        }
    }

    // Hết bộ nhớ hình thì có máy báo lỗi, có máy trả về rỗng.
    private function make(px as Number) as MapSheet? {
        try {
            var b = Graphics.createBufferedBitmap({:width => px, :height => px}).get();
            if (b instanceof Graphics.BufferedBitmap) {
                return new MapSheet(b, px / 2);
            }
        } catch (e) {
        }
        return null;
    }

    // Có gì để hiện chưa.
    function ready() as Boolean {
        var f = _front;
        return f != null && f.zoom >= 0;
    }

    // Vẽ tiếp một ít nếu cần. (lat, lon): vị trí vừa nhận; (e, n): xe đang ở đâu so với đó, mét; course: hướng đi, độ.
    // Trả về true khi còn việc dở.
    function work(zoom as Number, scale as Float, piece as RoadPiece?, route as Array<Number>,
            lat as Number, lon as Number, e as Float, n as Float, course as Number, moving as Boolean) as Boolean {
        var front = _front;
        var back = _back;
        if (front == null || back == null || piece == null) {
            return false;
        }
        if (_building && back.zoom != zoom) {
            _building = false; // vừa đổi mức nhìn nữa: bỏ tấm đang dở
        }
        if (!_building) {
            if (front.zoom == zoom && front.piece == piece && front.route == route && room(front, lat, lon, e, n) > (front.half - _seen) / 3) {
                return false;
            }
            begin(back, zoom, scale, piece, route, lat, lon, e, n, course, moving);
        }
        var start = System.getTimer();
        var done = paint(back, start + BUDGET_MS);
        _spent += System.getTimer() - start;
        if (done) {
            _building = false;
            buildMs = _spent;
            _front = back;
            _back = front;
        }
        return !done;
    }

    // Xe còn đi được bao nhiêu điểm ảnh nữa thì lộ mép tấm ảnh.
    private function room(s as MapSheet, lat as Number, lon as Number, e as Float, n as Float) as Float {
        var x = ((lon - s.lon) * s.perLon + e) * s.scale;
        var y = ((lat - s.lat) * Geometry.M_PER_UNIT + n) * s.scale;
        return s.half - _seen - Math.sqrt(x * x + y * y).toFloat();
    }

    private function begin(s as MapSheet, zoom as Number, scale as Float, piece as RoadPiece, route as Array<Number>,
            lat as Number, lon as Number, e as Float, n as Float, course as Number, moving as Boolean) as Void {
        // Đang chạy thì đặt tâm lệch về phía trước, để dùng được lâu hơn.
        var lead = moving ? (s.half - _seen) * 0.6 / scale : 0.0;
        var c = Math.toRadians(course);
        s.perLon = Geometry.perLon(lat);
        s.lat = lat + Math.round((n + lead * Math.cos(c)) / Geometry.M_PER_UNIT).toNumber();
        s.lon = lon + Math.round((e + lead * Math.sin(c)) / s.perLon).toNumber();
        s.zoom = zoom;
        s.scale = scale;
        s.piece = piece;
        s.route = route;
        var dc = s.bitmap.getDc();
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
        dc.clear();
        if (dc has :setAntiAlias) {
            dc.setAntiAlias(true);
        }
        _building = true;
        _roadsDone = false;
        _at = 0;
        _spent = 0;
    }

    private function paint(s as MapSheet, until as Number) as Boolean {
        var dc = s.bitmap.getDc();
        var piece = s.piece;
        if (!_roadsDone && piece != null) {
            var k = s.scale * piece.unit;
            var tx = s.half + ((piece.lon - s.lon) * s.perLon * s.scale).toFloat();
            var ty = s.half - ((piece.lat - s.lat) * Geometry.M_PER_UNIT * s.scale).toFloat();
            _at = Strokes.roads(dc, piece.points, s.zoom, k, 0.0, tx, ty, 0, 0, 2 * s.half, 2 * s.half, _at, until);
            if (_at < piece.points.size()) {
                return false;
            }
            _roadsDone = true;
            _at = 0;
        }
        var r = s.route;
        if (r == null) {
            return true;
        }
        _at = Strokes.route(dc, r, s.zoom, s.lat, s.lon, s.perLon, s.scale, 0.0, s.half.toFloat(), s.half.toFloat(), 2 * s.half, 2 * s.half, _at, until);
        return _at >= r.size();
    }

    // Hiện tấm ảnh lên màn, xe ở (cx, cy). (a, b): tỉ lệ nhân cos, sin của hướng đang nhìn.
    function show(dc as Graphics.Dc, lat as Number, lon as Number, e as Float, n as Float,
            a as Float, b as Float, cx as Number, cy as Float, fine as Boolean) as Void {
        var s = _front;
        if (s == null || s.zoom < 0) {
            return;
        }
        var ce = (lon - s.lon) * s.perLon + e;
        var cn = (lat - s.lat) * Geometry.M_PER_UNIT + n;
        var ar = a / s.scale; // mức nhìn vừa đổi mà tấm mới chưa xong thì phóng tạm tấm cũ
        var br = b / s.scale;
        var h = s.half;
        var t = new Graphics.AffineTransform();
        t.setMatrix([ar, br, cx - h * (ar + br) - a * ce + b * cn,
            -br, ar, cy + h * (br - ar) + b * ce + a * cn] as [Float, Float, Float, Float, Float, Float]);
        dc.drawBitmap2(0, 0, s.bitmap, {
            :transform => t,
            :filterMode => fine ? Graphics.FILTER_MODE_BILINEAR : Graphics.FILTER_MODE_POINT
        });
    }
}

module Geometry {
    const M_PER_UNIT = 1.1132;              // 1/100000 độ vĩ bằng bấy nhiêu mét

    function perLon(lat as Number) as Float {
        return (M_PER_UNIT * Math.cos(Math.toRadians(lat / 100000.0))).toFloat();
    }

    // Góc từ hướng a sang hướng b, -180..180, dương là sang phải.
    function turn(a as Numeric, b as Numeric) as Float {
        var d = (b - a).toFloat();
        while (d > 180) {
            d -= 360;
        }
        while (d < -180) {
            d += 360;
        }
        return d;
    }
}

// Nét đường và nét tuyến. Màn = (east * a - north * b + tx, ty - east * b - north * a).
// Vẽ từ số thứ from tới khi hết hoặc quá giờ until, trả về số kế tiếp cần vẽ.
module Strokes {
    const ROUTE_COLOR = 0x2E8BFF;
    // Theo cấp đường: 0 cao tốc và quốc lộ, 1 đường chính, 2–3 nhỏ dần, 4 phố, 5 ngõ.
    const COLORS = [0xF0A830, 0xD9C36A, 0xB4B8BE, 0x9298A0, 0x7C838F, 0x5C636E];
    const WIDTHS = [[13, 11, 9, 7, 5, 3], [10, 8, 7, 5, 3, 2], [7, 5, 4, 2, 1, 1], [5, 4, 3, 2, 1, 1]];
    const CHECK_EVERY = 24;

    // Mỗi số là một điểm, xem protocol/messages.md.
    function roads(dc as Graphics.Dc, q as Array<Number>, zoom as Number, a as Float, b as Float, tx as Float, ty as Float,
            left as Numeric, top as Numeric, right as Numeric, bottom as Numeric, from as Number, until as Number) as Number {
        var widths = WIDTHS[zoom] as Array<Number>;
        var kind = -1;
        var joint = 0;          // bán kính chấm tròn che khe hở ở chỗ gấp khúc của nét dày
        var px = 0.0;
        var py = 0.0;
        var i = from;
        // Lần trước dừng giữa một con đường: lùi về đầu con đường đó thì vẽ thừa, nên chỉ lùi một điểm và tìm lại cấp đường.
        var resume = from > 0 && from < q.size() && (q[from] & 0x20000000) == 0;
        if (resume) {
            i = from - 1;
        }
        for (var c = 0; i < q.size(); i++) {
            c++;
            if (c % CHECK_EVERY == 0 && System.getTimer() - until >= 0) {
                break;
            }
            var v = q[i];
            var e = (v & 0x1FFF) - 4096;
            var n = ((v >> 13) & 0x1FFF) - 4096;
            var x = e * a - n * b + tx;
            var y = ty - e * b - n * a;
            var starts = (v & 0x20000000) != 0;
            if (starts || resume) {
                var k = (v >> 26) & 7;
                if (k != kind && k < COLORS.size()) {
                    kind = k;
                    var width = widths[k];
                    joint = (width >= 7) ? width / 2 : 0;
                    dc.setPenWidth(width);
                    dc.setColor(COLORS[k] as Number, Graphics.COLOR_TRANSPARENT);
                }
                resume = false;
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
        return i;
    }

    // Tuyến tự tính, hoặc khúc qua góc rẽ sắp tới khi Google Maps dẫn. (lat, lon) hiện ở (cx, cy).
    function route(dc as Graphics.Dc, r as Array<Number>, zoom as Number, lat as Number, lon as Number, perLon as Float,
            a as Float, b as Float, cx as Float, cy as Float, w as Number, h as Number, from as Number, until as Number) as Number {
        dc.setPenWidth((zoom >= 2) ? 7 : 10);
        dc.setColor(ROUTE_COLOR, Graphics.COLOR_TRANSPARENT);
        var px = 0.0;
        var py = 0.0;
        var first = (from >= 2) ? from - 2 : 0;
        var i = first;
        for (var c = 0; i + 1 < r.size(); i += 2) {
            c++;
            if (c % CHECK_EVERY == 0 && System.getTimer() - until >= 0) {
                break;
            }
            var e = (r[i + 1] - lon) * perLon;
            var n = (r[i] - lat) * Geometry.M_PER_UNIT;
            var x = cx + e * a - n * b;
            var y = cy - e * b - n * a;
            if (i > first && !((x < 0 && px < 0) || (x > w && px > w) || (y < 0 && py < 0) || (y > h && py > h))) {
                dc.drawLine(px, py, x, y);
                dc.fillCircle(x, y, (zoom >= 2) ? 3 : 5);
            }
            px = x;
            py = y;
        }
        dc.setPenWidth(1);
        return (i + 1 < r.size()) ? i : r.size();
    }
}
