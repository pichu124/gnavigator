import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.Position;
import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

// Trang phụ: bản đồ Garmin có sẵn trên đồng hồ, có tên đường và hồ sông nhưng nạp chậm, không bám kịp xe.
// Trang bản đồ chính là LiveMap. Vị trí lấy từ điện thoại; điện thoại chưa gửi thì dùng GPS của đồng hồ.
// Đường tuyến chỉ có khi điện thoại tự tính tuyến; thông báo Google Maps không có hình tuyến.
//
// GPS chỉ bật khi trang này đang mở. Vẽ lại tối đa 5 giây một lần (hoặc ngay khi đổi bước), và chỉ
// dời khung bản đồ khi xe đã ra xa tâm, vì bản đồ nhấp nháy nếu cập nhật dày (bài thử 2).
class MapPage extends WatchUi.MapTrackView {
    const HALF_SIZES_M = [300, 700, 1500];   // nửa cạnh khung nhìn, đổi bằng nút Start
    const REDRAW_MS = 5000;
    const RECENTER_MS = 10000;
    const M_PER_DEG = 111320.0;
    const ROUTE_COLOR = 0x0055FF;

    private var _session as Session;
    private var _timer as Timer.Timer?;
    private var _zoom as Number = 1;
    private var _hasFix as Boolean = false;
    private var _lat as Double = 21.0285d;    // trước khi có vị trí: Hồ Gươm
    private var _lon as Double = 105.8522d;
    private var _areaLat as Double = 0.0d;    // tâm khung bản đồ đang đặt
    private var _areaLon as Double = 0.0d;
    private var _areaAtMs as Number = 0;
    private var _drawnAtMs as Number = 0;
    private var _drawnKey as String = "";
    private var _camerasVersion as Number = 0;
    private var _routeVersion as Number = 0;

    function initialize(session as Session) {
        MapTrackView.initialize();
        _session = session;
        setMapMode(WatchUi.MAP_MODE_PREVIEW);
        var s = System.getDeviceSettings();
        setScreenVisibleArea(0, 0, s.screenWidth, s.screenHeight);
        useLocation(Position.getInfo().position);
        _hasFix = false; // vị trí nhớ từ lần trước chỉ để mở đúng vùng, chưa phải vị trí hiện tại
        setArea();
    }

    function onShow() as Void {
        _session.mapOpen = true;
        startGps();
        var t = new Timer.Timer();
        t.start(method(:onTick), 1000, true);
        _timer = t;
    }

    // Mặc định app chỉ dùng vệ tinh GPS, rất khó bắt sóng trong ô tô; xin thêm các hệ khác và băng L5.
    private function startGps() as Void {
        var best = [Position.CONFIGURATION_GPS_GLONASS_GALILEO_BEIDOU_L1_L5, Position.CONFIGURATION_GPS_GLONASS_GALILEO_BEIDOU_L1];
        for (var i = 0; i < best.size(); i++) {
            if (Position.hasConfigurationSupport(best[i])) {
                Position.enableLocationEvents({:acquisitionType => Position.LOCATION_CONTINUOUS, :configuration => best[i]},
                    method(:onPosition));
                return;
            }
        }
        Position.enableLocationEvents(Position.LOCATION_CONTINUOUS, method(:onPosition));
    }

    function onHide() as Void {
        _session.mapOpen = false;
        _hasFix = false;
        Position.enableLocationEvents(Position.LOCATION_DISABLE, method(:onPosition));
        var t = _timer;
        if (t != null) {
            t.stop();
        }
        _timer = null;
    }

    function onPosition(info as Position.Info) as Void {
        if (!_session.positionIsFresh() && info.accuracy >= Position.QUALITY_POOR && useLocation(info.position)) {
            moved();
        }
    }

    private function moved() as Void {
        var first = !_hasFix;
        _hasFix = true;
        if (first || (movedFar() && System.getTimer() - _areaAtMs >= RECENTER_MS)) {
            setArea();
            redraw();
        }
    }

    function onTick() as Void {
        if (_session.positionIsFresh()) {
            _lat = _session.lat / 100000.0d;
            _lon = _session.lon / 100000.0d;
            moved();
        }
        placeObjects();
        if (!key().equals(_drawnKey) || System.getTimer() - _drawnAtMs >= REDRAW_MS) {
            redraw();
        }
    }

    function cycleZoom() as Void {
        _zoom = (_zoom + 1) % HALF_SIZES_M.size();
        setArea();
        redraw();
    }

    // Đường tuyến và ghim camera quanh đây; chỉ đặt lại khi điện thoại gửi dữ liệu mới.
    private function placeObjects() as Void {
        if (_camerasVersion == _session.camerasVersion && _routeVersion == _session.routeVersion) {
            return;
        }
        _camerasVersion = _session.camerasVersion;
        _routeVersion = _session.routeVersion;
        clear(); // xoá cả tuyến lẫn ghim cũ
        var r = _session.route;
        if (r.size() >= 4) {
            var line = new WatchUi.MapPolyline();
            line.setColor(ROUTE_COLOR);
            line.setWidth(8);
            for (var j = 0; j + 1 < r.size(); j += 2) {
                line.addLocation(location(r[j] / 100000.0d, r[j + 1] / 100000.0d));
            }
            setPolyline(line);
        }
        var q = _session.cameras;
        var markers = [] as Array<WatchUi.MapMarker>;
        for (var i = 0; i + 1 < q.size(); i += 2) {
            var m = new WatchUi.MapMarker(location(q[i] / 100000.0d, q[i + 1] / 100000.0d));
            m.setIcon(WatchUi.MAP_MARKER_ICON_PIN, 0, 0);
            markers.add(m);
        }
        if (markers.size() > 0) {
            setMapMarker(markers);
        }
        redraw();
    }

    private function redraw() as Void {
        _drawnAtMs = System.getTimer();
        _drawnKey = key();
        WatchUi.requestUpdate();
    }

    // Đổi khi sang bước khác, hết dẫn đường, đổi biển hoặc bắt đầu/thôi vượt tốc độ; còn lại chờ nhịp REDRAW_MS.
    private function key() as String {
        return _session.state.maneuver + "|" + _session.state.road + "|" + _session.guiding.toString()
            + "|" + _session.state.limit + "|" + _session.state.over.toString();
    }

    private function useLocation(loc as Position.Location?) as Boolean {
        if (loc == null) {
            return false;
        }
        var deg = loc.toDegrees();
        var lat = deg[0].toDouble();
        var lon = deg[1].toDouble();
        if (lat.abs() > 85.0d || lon.abs() >= 180.0d) {
            return false; // Garmin trả giá trị ngoài phạm vi khi chưa từng có vị trí
        }
        _lat = lat;
        _lon = lon;
        return true;
    }

    private function metersPerLonDegree() as Double {
        return M_PER_DEG * Math.cos(Math.toRadians(_lat)).toDouble();
    }

    private function movedFar() as Boolean {
        var limit = halfSize() * 0.25;
        var dy = (_lat - _areaLat).abs() * M_PER_DEG;
        var dx = (_lon - _areaLon).abs() * metersPerLonDegree();
        return dx > limit || dy > limit;
    }

    private function halfSize() as Number {
        return HALF_SIZES_M[_zoom] as Number;
    }

    private function setArea() as Void {
        var dLat = halfSize() / M_PER_DEG;
        var dLon = halfSize() / metersPerLonDegree();
        setMapVisibleArea(location(_lat + dLat, _lon - dLon), location(_lat - dLat, _lon + dLon));
        _areaLat = _lat;
        _areaLon = _lon;
        _areaAtMs = System.getTimer();
    }

    private function location(lat as Double, lon as Double) as Position.Location {
        return new Position.Location({:latitude => lat, :longitude => lon, :format => :degrees});
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        MapTrackView.onUpdate(dc);
        if (dc has :setAntiAlias) {
            dc.setAntiAlias(true);
        }
        MapFrame.draw(dc, _session, _hasFix ? "" : "Đang tìm vị trí");
    }
}

// Lên: bản đồ chạy theo xe. Xuống, Back: màn mũi tên. Start: đổi mức phóng.
class MapPageDelegate extends WatchUi.BehaviorDelegate {
    private var _view as MapPage;

    function initialize(view as MapPage) {
        BehaviorDelegate.initialize();
        _view = view;
    }

    function onNextPage() as Boolean {
        Pages.showNav();
        return true;
    }

    function onPreviousPage() as Boolean {
        Pages.showLive();
        return true;
    }

    function onBack() as Boolean {
        Pages.showNav();
        return true;
    }

    function onSelect() as Boolean {
        _view.cycleZoom();
        return true;
    }
}
