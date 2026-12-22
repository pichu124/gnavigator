import Toybox.Attention;
import Toybox.Graphics;
import Toybox.Lang;
import Toybox.System;
import Toybox.Timer;
import Toybox.WatchUi;

// Bài thử 3: đánh thức màn hình bằng Attention.backlight từ bộ hẹn giờ, và các kiểu rung.
// Start: phát kiểu rung tiếp theo. Giữ nút Lên: đổi chu kỳ đánh thức (tắt / 5 / 10 / 30 giây).
class WakeView extends WatchUi.View {
    const PERIODS = [0, 5000, 10000, 30000];
    private var _periodIdx as Number = 0;
    private var _timer as Timer.Timer;
    private var _wakes as Number = 0;
    private var _wakeErrors as Number = 0;
    private var _lastError as String = "";
    private var _vibeIdx as Number = -1;

    // Mỗi kiểu: tên và chuỗi [cường độ %, thời gian ms]; cường độ 0 là nghỉ.
    private var _vibes as Array<Array> = [
        ["Rẽ trái: 2 ngắn", [[100, 150], [0, 120], [100, 150]]],
        ["Rẽ phải: 1 dài", [[100, 600]]],
        ["Quay đầu: 3 ngắn", [[100, 120], [0, 100], [100, 120], [0, 100], [100, 120]]],
        ["Camera: dài-ngắn-dài", [[100, 400], [0, 150], [100, 120], [0, 150], [100, 400]]],
        ["Quá tốc độ: 4 rất ngắn", [[100, 80], [0, 80], [100, 80], [0, 80], [100, 80], [0, 80], [100, 80]]]
    ];

    function initialize() {
        View.initialize();
        _timer = new Timer.Timer();
    }

    function onHide() as Void {
        _timer.stop();
    }

    function onShow() as Void {
        restartTimer();
    }

    function cyclePeriod() as Void {
        _periodIdx = (_periodIdx + 1) % PERIODS.size();
        restartTimer();
        WatchUi.requestUpdate();
    }

    function playNextVibe() as Void {
        _vibeIdx = (_vibeIdx + 1) % _vibes.size();
        if (Attention has :vibrate) {
            var profiles = [] as Array<Attention.VibeProfile>;
            var steps = _vibes[_vibeIdx][1] as Array<Array<Number>>;
            for (var i = 0; i < steps.size(); i++) {
                profiles.add(new Attention.VibeProfile(steps[i][0], steps[i][1]));
            }
            Attention.vibrate(profiles);
        }
        WatchUi.requestUpdate();
    }

    function wake() as Void {
        _wakes += 1;
        if (Attention has :backlight) {
            try {
                Attention.backlight(true);
            } catch (e) {
                _wakeErrors += 1;
                var msg = e.getErrorMessage();
                _lastError = (msg != null) ? msg : "lỗi";
            }
        }
        WatchUi.requestUpdate();
    }

    private function restartTimer() as Void {
        _timer.stop();
        var p = PERIODS[_periodIdx] as Number;
        if (p > 0) {
            _timer.start(method(:wake), p, true);
        }
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_BLACK);
        dc.clear();
        var cx = dc.getWidth() / 2;
        var f = Graphics.FONT_SMALL;
        var lh = dc.getFontHeight(f);
        var p = PERIODS[_periodIdx] as Number;
        var vibeName = (_vibeIdx < 0) ? "-" : (_vibes[_vibeIdx][0] as String);
        var lines = [
            "3/3 Màn hình, rung",
            "Đánh thức: " + ((p == 0) ? "tắt" : (p / 1000).toString() + " s"),
            "Số lần: " + _wakes + "  lỗi: " + _wakeErrors,
            _lastError,
            "Rung: " + vibeName
        ];
        for (var i = 0; i < lines.size(); i++) {
            dc.drawText(cx, 70 + i * lh, f, lines[i], Graphics.TEXT_JUSTIFY_CENTER);
        }
        dc.drawText(cx, dc.getHeight() - 75, Graphics.FONT_XTINY, "Start: rung tiếp", Graphics.TEXT_JUSTIFY_CENTER);
        dc.drawText(cx, dc.getHeight() - 50, Graphics.FONT_XTINY, "Giữ Lên: đổi chu kỳ", Graphics.TEXT_JUSTIFY_CENTER);
    }
}
