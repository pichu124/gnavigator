import Toybox.Attention;
import Toybox.Lang;
import Toybox.System;
import Toybox.Timer;

// Rung theo sự kiện (docs/plan.md, "Kiểu rung khởi điểm"). Mã trùng trường "p" của thông điệp `a`.
// Forerunner luôn rung cùng một cường độ, nên các kiểu chỉ khác nhau về số nhịp và độ dài.
module Alerts {
    const SHORT_MS = 150;
    const LONG_MS = 500;
    const GAP_MS = 150;

    const REST_MS = 400;     // nghỉ giữa hai kiểu, dài hơn GAP_MS hẳn để không nghe thành một
    const MAX_WAITING = 2;

    var _waiting as Array<String> = [] as Array<String>;
    var _busyUntil as Number = 0; // kiểu đang rung xong lúc nào, tính cả nghỉ
    var _timer as Timer.Timer?;

    // Rung ngay, bỏ những gì đang chờ (bấm nút xem mẫu).
    function play(code as String) as Void {
        _waiting = [] as Array<String>;
        start(code);
    }

    // Rung theo lệnh của điện thoại. Lần gọi vibrate sau cắt ngang lần trước, nên kiểu đang rung dở thì đợi nó xong:
    // "rẽ phải" bị "vượt tốc độ" cắt giữa chừng sẽ thành kiểu khác. Báo rẽ được xếp trước camera và tốc độ.
    function enqueue(code as String) as Void {
        var wait = restMs();
        if (wait <= 0 && _waiting.size() == 0) {
            start(code);
            return;
        }
        var old = _waiting;
        var turn = isTurn(code);
        var list = [] as Array<String>;
        if (turn) {
            list.add(code);
        }
        for (var i = 0; i < old.size(); i++) {
            // Báo rẽ mới thay báo rẽ cũ đang chờ.
            if (!turn || !isTurn(old[i])) {
                list.add(old[i]);
            }
        }
        if (!turn) {
            list.add(code);
        }
        _waiting = (list.size() > MAX_WAITING) ? list.slice(0, MAX_WAITING) as Array<String> : list;
        later(wait);
    }

    function isTurn(code as String) as Boolean {
        return !(code.equals("K") || code.equals("V") || code.equals("X"));
    }

    // Còn bao lâu mới được rung tiếp. Đồng hồ đếm ms quay vòng thì số này lớn bất thường: coi như xong.
    function restMs() as Number {
        var ms = _busyUntil - System.getTimer();
        return (ms > 0 && ms < 5000) ? ms : 0;
    }

    function later(ms as Number) as Void {
        var t = _timer;
        if (t == null) {
            t = new Timer.Timer();
            _timer = t;
        } else {
            t.stop();
        }
        t.start(new Lang.Method(Alerts, :onRest), (ms < 50) ? 50 : ms, false);
    }

    function onRest() as Void {
        if (_waiting.size() == 0) {
            return;
        }
        var code = _waiting[0];
        _waiting = _waiting.slice(1, null) as Array<String>;
        start(code);
        if (_waiting.size() > 0) {
            later(restMs());
        }
    }

    function start(code as String) as Void {
        var pulses = pulsesFor(code);
        if (Attention has :vibrate) {
            var profiles = [] as Array<Attention.VibeProfile>;
            var total = 0;
            for (var i = 0; i < pulses.size(); i++) {
                if (i > 0) {
                    profiles.add(new Attention.VibeProfile(0, GAP_MS));
                    total += GAP_MS;
                }
                profiles.add(new Attention.VibeProfile(100, pulses[i]));
                total += pulses[i];
            }
            _busyUntil = System.getTimer() + total + REST_MS;
            try {
                Attention.vibrate(profiles);
            } catch (e) {
                // App đang bị app khác che thì hệ thống không cho rung.
            }
        }
        if (Attention has :backlight) {
            try {
                Attention.backlight(true);
            } catch (e) {
                // Màn AMOLED không cho giữ sáng quá lâu; đã rung nên bỏ qua.
            }
        }
    }

    function pulsesFor(code as String) as Array<Number> {
        if (code.equals("L")) {
            return [SHORT_MS, SHORT_MS] as Array<Number>;
        } else if (code.equals("R")) {
            return [SHORT_MS, SHORT_MS, SHORT_MS] as Array<Number>;
        } else if (code.equals("U")) {
            return [LONG_MS, SHORT_MS, SHORT_MS] as Array<Number>;
        } else if (code.equals("O")) {
            return [SHORT_MS, SHORT_MS, SHORT_MS, SHORT_MS] as Array<Number>;
        } else if (code.equals("D")) {
            return [1500] as Array<Number>;
        } else if (code.equals("K")) {
            return [LONG_MS] as Array<Number>;          // camera phía trước
        } else if (code.equals("V")) {
            return [LONG_MS, LONG_MS] as Array<Number>; // đang vượt tốc độ
        } else if (code.equals("X")) {
            return [SHORT_MS, LONG_MS, SHORT_MS, LONG_MS] as Array<Number>; // mất liên lạc với điện thoại
        }
        return [SHORT_MS] as Array<Number>;             // mũi tên chưa nhận ra
    }
}
