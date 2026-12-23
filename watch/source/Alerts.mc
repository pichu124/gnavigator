import Toybox.Attention;
import Toybox.Lang;

// Rung theo sự kiện (docs/plan.md, "Kiểu rung khởi điểm"). Mã trùng trường "p" của thông điệp `a`.
// Forerunner luôn rung cùng một cường độ, nên các kiểu chỉ khác nhau về số nhịp và độ dài.
module Alerts {
    const SHORT_MS = 150;
    const LONG_MS = 500;
    const GAP_MS = 150;

    function play(code as String) as Void {
        var pulses = pulsesFor(code);
        if (Attention has :vibrate) {
            var profiles = [] as Array<Attention.VibeProfile>;
            for (var i = 0; i < pulses.size(); i++) {
                if (i > 0) {
                    profiles.add(new Attention.VibeProfile(0, GAP_MS));
                }
                profiles.add(new Attention.VibeProfile(100, pulses[i]));
            }
            Attention.vibrate(profiles);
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
        }
        return [SHORT_MS] as Array<Number>;             // mũi tên chưa nhận ra
    }
}
