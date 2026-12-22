import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;
import Toybox.Position;
import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

// Bài thử 2: bản đồ quanh Hồ Gươm, đường tuyến 200 điểm, 20 điểm đánh dấu, một điểm "xe"
// chạy dọc tuyến, chữ vẽ đè lên trên. Góc trên ghi bộ nhớ đang dùng.
// Nút Start đổi chế độ cập nhật (để tìm nguyên nhân nền bản đồ nhấp nháy, lần chạy 22/12):
// 3 giây / 10 giây / dừng (không đặt lại ghim, không vẽ lại).
class MapSpikeView extends WatchUi.MapView {
    const N = 200;
    private var _route as Array<Position.Location> = [];
    private var _cameras as Array<WatchUi.MapMarker> = [];
    private var _timer as Timer.Timer;
    private var _i as Number = 0;
    private var _ticks as Number = 0;
    private var _lastTickMs as Number = 0;
    private var _worstTickMs as Number = 0;
    const MODES = [3000, 10000, 0];
    private var _mode as Number = 0;

    function initialize() {
        MapView.initialize();
        _timer = new Timer.Timer();
        setMapMode(WatchUi.MAP_MODE_PREVIEW);
        setMapVisibleArea(loc(21.040, 105.835), loc(21.010, 105.870));
        var s = System.getDeviceSettings();
        setScreenVisibleArea(0, 0, s.screenWidth, s.screenHeight);

        // Tuyến giả: một đường lượn từ phía bắc xuống phía nam hồ.
        var line = new WatchUi.MapPolyline();
        line.setColor(Graphics.COLOR_BLUE);
        line.setWidth(4);
        for (var i = 0; i < N; i++) {
            var f = i.toFloat() / (N - 1);
            var p = loc(21.036 - 0.022 * f, 105.846 + 0.006 * Math.sin(f * 12.0));
            _route.add(p);
            line.addLocation(p);
        }
        setPolyline(line);

        for (var k = 0; k < 20; k++) {
            var m = new WatchUi.MapMarker(_route[k * 10 + 5]);
            m.setIcon(WatchUi.MAP_MARKER_ICON_PIN, 0, 0);
            m.setLabel("C" + (k + 1));
            _cameras.add(m);
        }
        placeMarkers();
    }

    function onShow() as Void {
        startTimer();
    }

    function cycleMode() as Void {
        _mode = (_mode + 1) % MODES.size();
        startTimer();
        WatchUi.requestUpdate();
    }

    private function startTimer() as Void {
        _timer.stop();
        var p = MODES[_mode] as Number;
        if (p > 0) {
            _timer.start(method(:tick), p, true);
        }
    }

    private function modeLabel() as String {
        var p = MODES[_mode] as Number;
        return (p == 0) ? "dừng" : (p / 1000).toString() + " s";
    }

    function onHide() as Void {
        _timer.stop();
    }

    function tick() as Void {
        var t0 = System.getTimer();
        _i = (_i + 4) % N;
        _ticks += 1;
        placeMarkers();
        WatchUi.requestUpdate();
        _lastTickMs = System.getTimer() - t0;
        if (_lastTickMs > _worstTickMs) {
            _worstTickMs = _lastTickMs;
        }
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        MapView.onUpdate(dc);
        var stats = System.getSystemStats();
        var cx = dc.getWidth() / 2;
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_BLACK);
        dc.drawText(cx, 30, Graphics.FONT_XTINY,
            "2/3 Bản đồ  " + (stats.usedMemory / 1024) + "/" + (stats.totalMemory / 1024) + " kB",
            Graphics.TEXT_JUSTIFY_CENTER);
        dc.drawText(cx, dc.getHeight() - 110, Graphics.FONT_SMALL, "250 m  Hàng Bài",
            Graphics.TEXT_JUSTIFY_CENTER);
        dc.drawText(cx, dc.getHeight() - 60, Graphics.FONT_XTINY,
            "Start: " + modeLabel() + "  nhịp " + _ticks,
            Graphics.TEXT_JUSTIFY_CENTER);
    }

    private function placeMarkers() as Void {
        var car = new WatchUi.MapMarker(_route[_i]);
        car.setIcon(WatchUi.MAP_MARKER_ICON_PIN, 0, 0);
        car.setLabel("Xe");
        var all = _cameras.slice(0, null);
        all.add(car);
        setMapMarker(all);
    }

    private function loc(lat as Float, lon as Float) as Position.Location {
        return new Position.Location({:latitude => lat, :longitude => lon, :format => :degrees});
    }
}
