import Toybox.Graphics;
import Toybox.Lang;
import Toybox.Math;

// Vẽ mũi tên dẫn đường bằng hình khối, trong khung toạ độ đơn vị khoảng -50..50 nhân với hệ số s.
// Mã kiểu bước (giống thông điệp `g`, trường "m"):
//   "S" đi thẳng, "L" rẽ trái, "R" rẽ phải, "U" quay đầu (vòng bên trái), "O" vòng xuyến,
//   "M" nhập vào đường chính, "C" hai nhánh nhập làm một (đi tiếp), "D" điểm đến, khác: không rõ.
module Arrows {
    const DIM_COLOR = 0x8A8A8A;

    function draw(dc as Graphics.Dc, code as String, cx as Number, cy as Number, s as Float, exitTurn as Number, color as Number) as Void {
        if (dc has :setAntiAlias) {
            dc.setAntiAlias(true);
        }
        var pen = (12 * s).toNumber();
        dc.setPenWidth(pen);
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);

        if (code.equals("S")) {
            line(dc, cx, cy, s, 0, 45, 0, -24);
            head(dc, cx, cy, s, 0, -46, 0, -1);
        } else if (code.equals("R")) {
            turn(dc, cx, cy, s, 1);
        } else if (code.equals("L")) {
            turn(dc, cx, cy, s, -1);
        } else if (code.equals("U")) {
            line(dc, cx, cy, s, 20, 45, 20, -10);
            dc.drawArc(px(cx, s, 0), py(cy, s, -10), (20 * s).toNumber(), Graphics.ARC_COUNTER_CLOCKWISE, 0, 180);
            line(dc, cx, cy, s, -20, -10, -20, 12);
            joint(dc, cx, cy, s, 20, -10, pen);
            joint(dc, cx, cy, s, -20, -10, pen);
            head(dc, cx, cy, s, -20, 36, 0, 1);
        } else if (code.equals("O")) {
            roundabout(dc, cx, cy, s, exitTurn, color);
        } else if (code.equals("M")) {
            dc.setColor(DIM_COLOR, Graphics.COLOR_TRANSPARENT);
            line(dc, cx, cy, s, -34, 42, 8, 2);
            dc.setColor(color, Graphics.COLOR_TRANSPARENT);
            line(dc, cx, cy, s, 8, 45, 8, -24);
            head(dc, cx, cy, s, 8, -46, 0, -1);
        } else if (code.equals("C")) {
            line(dc, cx, cy, s, -26, 45, 0, 8);
            line(dc, cx, cy, s, 26, 45, 0, 8);
            line(dc, cx, cy, s, 0, 8, 0, -24);
            joint(dc, cx, cy, s, 0, 8, pen);
            head(dc, cx, cy, s, 0, -46, 0, -1);
        } else if (code.equals("D")) {
            dc.fillCircle(px(cx, s, 0), py(cy, s, -14), (25 * s).toNumber());
            dc.fillPolygon([
                [px(cx, s, -21), py(cy, s, 0)],
                [px(cx, s, 21), py(cy, s, 0)],
                [px(cx, s, 0), py(cy, s, 42)]
            ]);
            dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
            dc.fillCircle(px(cx, s, 0), py(cy, s, -14), (9 * s).toNumber());
        } else {
            dc.drawText(cx, cy, (s < 0.8) ? Graphics.FONT_MEDIUM : Graphics.FONT_LARGE, "?",
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        }
        dc.setPenWidth(1);
    }

    // Vòng xuyến: vào từ dưới, chạy ngược chiều kim đồng hồ tới lối ra. exitTurn: độ, 0 là đi thẳng, dương là bên phải.
    function roundabout(dc as Graphics.Dc, cx as Number, cy as Number, s as Float, exitTurn as Number, color as Number) as Void {
        var pen = (10 * s).toNumber();
        var t = exitTurn;
        // Ra sát chỗ vào thì vẽ lệch ra, để lối ra không đè lên lối vào. Dương là ngoặt phải ở lối đầu, âm là đi gần hết vòng.
        if (t > 130) {
            t = 130;
        } else if (t < -130) {
            t = -130;
        }
        dc.setColor(DIM_COLOR, Graphics.COLOR_TRANSPARENT);
        dc.setPenWidth((8 * s).toNumber());
        dc.drawCircle(px(cx, s, 0), py(cy, s, 0), (18 * s).toNumber());
        dc.setPenWidth(pen);
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        line(dc, cx, cy, s, 0, 45, 0, 18);
        dc.drawArc(px(cx, s, 0), py(cy, s, 0), (18 * s).toNumber(), Graphics.ARC_COUNTER_CLOCKWISE, 270, (450 - t) % 360);
        var dx = Math.sin(Math.toRadians(t)).toFloat();
        var dy = -Math.cos(Math.toRadians(t)).toFloat();
        line(dc, cx, cy, s, 18 * dx, 18 * dy, 36 * dx, 36 * dy);
        joint(dc, cx, cy, s, 0, 18, pen);
        joint(dc, cx, cy, s, 18 * dx, 18 * dy, pen);
        tip(dc, cx, cy, s, 52 * dx, 52 * dy, dx, dy, 20, 16);
    }

    // Rẽ trái (dir = -1) hoặc phải (dir = 1): đi lên, vòng góc, đi ngang.
    function turn(dc as Graphics.Dc, cx as Number, cy as Number, s as Float, dir as Number) as Void {
        var pen = (12 * s).toNumber();
        line(dc, cx, cy, s, -20 * dir, 45, -20 * dir, 0);
        if (dir > 0) {
            dc.drawArc(px(cx, s, 5), py(cy, s, 0), (25 * s).toNumber(), Graphics.ARC_CLOCKWISE, 180, 90);
        } else {
            dc.drawArc(px(cx, s, -5), py(cy, s, 0), (25 * s).toNumber(), Graphics.ARC_COUNTER_CLOCKWISE, 0, 90);
        }
        line(dc, cx, cy, s, 5 * dir, -25, 28 * dir, -25);
        joint(dc, cx, cy, s, -20 * dir, 0, pen);
        joint(dc, cx, cy, s, 5 * dir, -25, pen);
        head(dc, cx, cy, s, 50 * dir, -25, dir, 0);
    }

    function line(dc as Graphics.Dc, cx as Number, cy as Number, s as Float,
            x1 as Numeric, y1 as Numeric, x2 as Numeric, y2 as Numeric) as Void {
        dc.drawLine(px(cx, s, x1), py(cy, s, y1), px(cx, s, x2), py(cy, s, y2));
    }

    // Chấm tròn ở chỗ nối hai nét cho liền.
    function joint(dc as Graphics.Dc, cx as Number, cy as Number, s as Float,
            x as Numeric, y as Numeric, pen as Number) as Void {
        dc.fillCircle(px(cx, s, x), py(cy, s, y), pen / 2);
    }

    // Đầu mũi tên tam giác, đỉnh tại (tx, ty), hướng (dx, dy) dài bằng 1.
    function head(dc as Graphics.Dc, cx as Number, cy as Number, s as Float,
            tx as Numeric, ty as Numeric, dx as Numeric, dy as Numeric) as Void {
        tip(dc, cx, cy, s, tx, ty, dx, dy, 24, 21);
    }

    function tip(dc as Graphics.Dc, cx as Number, cy as Number, s as Float,
            tx as Numeric, ty as Numeric, dx as Numeric, dy as Numeric, len as Number, half as Number) as Void {
        var bx = tx - dx * len;
        var by = ty - dy * len;
        dc.fillPolygon([
            [px(cx, s, tx), py(cy, s, ty)],
            [px(cx, s, bx - dy * half), py(cy, s, by + dx * half)],
            [px(cx, s, bx + dy * half), py(cy, s, by - dx * half)]
        ]);
    }

    function px(cx as Number, s as Float, x as Numeric) as Number {
        return (cx + x * s).toNumber();
    }

    function py(cy as Number, s as Float, y as Numeric) as Number {
        return (cy + y * s).toNumber();
    }
}
