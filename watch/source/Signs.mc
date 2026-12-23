import Toybox.Graphics;
import Toybox.Lang;

// Biển giới hạn tốc độ và biểu tượng camera, dùng chung cho màn mũi tên và trang bản đồ.
module Signs {
    // Biển giới hạn: viền đỏ nền trắng; đang vượt: nền đỏ chữ trắng; giá trị mặc định theo luật: viền xám.
    function speed(dc as Graphics.Dc, state as NavState, x as Number, y as Number, r as Number) as Void {
        if (state.limit <= 0) {
            return;
        }
        var ring = state.limitConfirmed ? Graphics.COLOR_RED : Graphics.COLOR_DK_GRAY;
        dc.setColor(state.over ? Graphics.COLOR_RED : ring, Graphics.COLOR_TRANSPARENT);
        dc.fillCircle(x, y, r);
        dc.setColor(state.over ? Graphics.COLOR_RED : Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.fillCircle(x, y, r - (r / 5) - 1);
        dc.setColor(state.over ? Graphics.COLOR_WHITE : Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
        var font = (state.limit >= 100) ? Graphics.FONT_XTINY : Graphics.FONT_TINY;
        dc.drawText(x, y, font, state.limit.toString(),
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    // Biểu tượng camera vàng và khoảng cách bên dưới.
    function camera(dc as Graphics.Dc, state as NavState, x as Number, y as Number, s as Float) as Void {
        if (state.cameraM < 0) {
            return;
        }
        var bw = (40 * s).toNumber();
        var bh = (26 * s).toNumber();
        dc.setColor(Graphics.COLOR_YELLOW, Graphics.COLOR_TRANSPARENT);
        dc.fillRoundedRectangle(x - bw / 2, y - bh / 2 - (6 * s).toNumber(), bw, bh, (5 * s).toNumber());
        dc.fillRectangle(x - (8 * s).toNumber(), y - bh / 2 - (11 * s).toNumber(), (16 * s).toNumber(), (6 * s).toNumber());
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
        dc.fillCircle(x, y - (6 * s).toNumber(), (8 * s).toNumber());
        var d = Format.distance(state.cameraM);
        dc.setColor(Graphics.COLOR_YELLOW, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, y + (22 * s).toNumber(), Graphics.FONT_XTINY, d[0] + " " + d[1],
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }
}
