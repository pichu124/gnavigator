import Toybox.Lang;
import Toybox.Math;
import Toybox.System;

// Chỗ vẽ xe ở từng khung hình. Vị trí từ điện thoại mỗi giây hoặc vài giây mới tới một lần; giữa hai lần xe được đẩy tới
// theo tốc độ, dọc theo tuyến nếu đang ở trên tuyến, nên khúc cua không bị đi thẳng rồi giật về. Tin mới tới lệch với chỗ
// đang vẽ thì trượt dần về, không nhảy.
class Glide {
    const MAX_AHEAD_MS = 5000;         // không đoán xa hơn, lỡ xe đã dừng
    const PULL_MS = 500.0;             // độ lệch giảm khoảng hai phần ba sau chừng này
    const TURN_MS = 450.0;
    const JUMP_M = 80;                 // lệch quá chừng này thì về luôn
    const ON_ROUTE_M = 25;
    const SAME_WAY_DEG = 60;
    const CORNER_DEG = 40;
    const CORNER_MPS = 8.5;            // vào cua gắt nhanh nhất chừng này (30 km/h)
    const BRAKE = 3.5;                 // phanh gấp nhất chừng này, m/s²

    var east as Float = 0.0;           // xe cách vị trí vừa nhận bao nhiêu mét
    var north as Float = 0.0;
    var heading as Float = 0.0;        // hướng đang vẽ
    var moving as Boolean = false;     // khung hình sau còn khác khung này không

    private var _session as Session;
    private var _lat as Number = 0;
    private var _lon as Number = 0;
    private var _fixMs as Number = -1;
    private var _perLon as Float = 1.0;
    private var _offE as Float = 0.0;  // độ lệch còn phải trượt
    private var _offN as Float = 0.0;
    private var _ms as Number = 0;
    private var _seg as Number = -1;   // đoạn tuyến xe đang ở: chỉ số của điểm đầu; -1: không ở trên tuyến
    private var _segRoute as Array<Number>?;
    private var _segE as Float = 0.0;  // hình chiếu của vị trí vừa nhận lên tuyến
    private var _segN as Float = 0.0;
    private var _segWay as Float = 0.0;
    private var _way as Float = 0.0;   // hướng của tuyến, hoặc hướng xe, ở chỗ đang vẽ
    private var _aimE as Float = 0.0;
    private var _aimN as Float = 0.0;

    function initialize(session as Session) {
        _session = session;
    }

    // Mở trang: bắt đầu từ đúng vị trí hiện tại.
    function reset() as Void {
        _fixMs = -1;
        heading = _session.heading.toFloat();
        _ms = System.getTimer();
    }

    // compass: hướng của đồng hồ khi đứng yên hoặc đi bộ; null thì nhìn theo hướng xe.
    function step(compass as Number?) as Void {
        var now = System.getTimer();
        var dt = now - _ms;
        _ms = now;
        if (dt < 0 || dt > 2000) {
            dt = 2000;
        }
        if (_session.positionMs != _fixMs || _session.lat != _lat || _session.lon != _lon || _segRoute != _session.route) {
            arrive();
        }
        aim(now);

        var keep = PULL_MS / (PULL_MS + dt);
        _offE *= keep;
        _offN *= keep;
        east = _aimE + _offE;
        north = _aimN + _offN;

        var d = Geometry.turn(heading, (compass == null) ? _way : compass);
        heading += (d > 120 || d < -120) ? d : d * (1.0 - TURN_MS / (TURN_MS + dt)); // vừa quay đầu thì quay luôn
        if (heading < 0) {
            heading += 360;
        } else if (heading >= 360) {
            heading -= 360;
        }
        moving = (_session.headingKnown && _session.runKmh > 2 && now - _session.positionMs < MAX_AHEAD_MS)
            || d.abs() > 2 || _offE.abs() + _offN.abs() > 1;
    }

    // Vừa có vị trí mới, hoặc tuyến mới: chỗ phải tới đổi, còn chỗ đang vẽ thì giữ nguyên rồi trượt dần.
    private function arrive() as Void {
        var s = _session;
        var first = _fixMs == -1;
        _perLon = Geometry.perLon(s.lat);
        east += (_lon - s.lon) * _perLon;
        north += (_lat - s.lat) * Geometry.M_PER_UNIT;
        _lat = s.lat;
        _lon = s.lon;
        _fixMs = s.positionMs;
        findSegment();
        aim(System.getTimer());
        _offE = east - _aimE;
        _offN = north - _aimN;
        if (first || _offE * _offE + _offN * _offN > JUMP_M * JUMP_M) {
            _offE = 0.0;
            _offN = 0.0;
        }
    }

    private function findSegment() as Void {
        var r = _session.route;
        _segRoute = r;
        _seg = -1;
        if (!_session.headingKnown) {
            return;
        }
        var best = (ON_ROUTE_M * ON_ROUTE_M).toFloat();
        var ae = 0.0;
        var an = 0.0;
        for (var i = 0; i + 1 < r.size(); i += 2) {
            var be = (r[i + 1] - _lon) * _perLon;
            var bn = (r[i] - _lat) * Geometry.M_PER_UNIT;
            if (i > 0) {
                var de = be - ae;
                var dn = bn - an;
                var len2 = de * de + dn * dn;
                if (len2 > 0) {
                    var t = -(ae * de + an * dn) / len2;
                    t = (t < 0) ? 0.0 : ((t > 1) ? 1.0 : t);
                    var pe = ae + t * de;
                    var pn = an + t * dn;
                    var d2 = pe * pe + pn * pn;
                    var along = bearing(de, dn);
                    if (d2 < best && Geometry.turn(_session.heading, along).abs() < SAME_WAY_DEG) {
                        best = d2;
                        _seg = i - 2;
                        _segE = pe.toFloat();
                        _segN = pn.toFloat();
                        _segWay = along;
                    }
                }
            }
            ae = be;
            an = bn;
        }
    }

    // Xe phải ở đâu lúc này.
    private function aim(now as Number) as Void {
        var s = _session;
        var ahead = now - s.positionMs;
        ahead = (ahead > MAX_AHEAD_MS) ? MAX_AHEAD_MS : ((ahead < 0) ? 0 : ahead);
        var run = (s.headingKnown && s.runKmh > 0) ? s.runKmh * ahead / 3600.0 : 0.0;
        var r = _segRoute;
        _way = (_seg < 0) ? s.heading.toFloat() : _segWay;
        if (_seg < 0 || r == null) {
            var c = Math.toRadians(s.heading);
            _aimE = (run * Math.sin(c)).toFloat();
            _aimN = (run * Math.cos(c)).toFloat();
            return;
        }
        var e = _segE;
        var n = _segN;
        // Xe không nằm đúng giữa nét tuyến: giữ độ lệch đó, chỉ đi theo hướng của tuyến.
        var sideE = -_segE;
        var sideN = -_segN;
        var gone = 0.0;
        for (var i = _seg + 2; i + 1 < r.size(); i += 2) {
            var de = (r[i + 1] - _lon) * _perLon - e;
            var dn = (r[i] - _lat) * Geometry.M_PER_UNIT - n;
            var len = Math.sqrt(de * de + dn * dn).toFloat();
            if (len > 0) {
                // Sát cuối đoạn thì phần còn lại quá ngắn để tính hướng: dùng hướng của cả đoạn.
                var way = (i == _seg + 2) ? _segWay : bearing(de, dn);
                var bend = Geometry.turn(_way, way).abs();
                if (i != _seg + 2 && bend > CORNER_DEG && tooFast(gone)) {
                    break; // nhanh thế này không kịp rẽ: xe đang đi thẳng, không theo tuyến
                }
                if (i == _seg + 2 || bend < 150) { // tuyến quay đầu thì đợi xe quay thật
                    _way = way;
                } else {
                    run = 0.0;
                    break;
                }
                if (run <= len) {
                    e += de * run / len;
                    n += dn * run / len;
                    run = 0.0;
                    break;
                }
                run -= len;
                gone += len;
                e += de;
                n += dn;
            }
        }
        // Hết nét mà còn đi: Google Maps dẫn thì nét chỉ là khúc quanh chỗ rẽ, nên đi thẳng tiếp.
        var w = Math.toRadians(_way);
        _aimE = (e + sideE + run * Math.sin(w)).toFloat();
        _aimN = (n + sideN + run * Math.cos(w)).toFloat();
    }

    // Còn [m] mét tới khúc cua mà tốc độ này thì có phanh gấp cũng không kịp.
    private function tooFast(m as Float) as Boolean {
        var v = _session.runKmh / 3.6;
        return v * v > CORNER_MPS * CORNER_MPS + 2 * BRAKE * m;
    }

    private function bearing(e as Numeric, n as Numeric) as Float {
        return Math.toDegrees(Math.atan2(e, n)).toFloat();
    }
}
