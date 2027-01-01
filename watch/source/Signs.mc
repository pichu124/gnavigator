import Toybox.Graphics;
import Toybox.Lang;

// Biển giới hạn tốc độ và biểu tượng camera, dùng chung cho màn mũi tên và trang bản đồ.
module Signs {
    // Biển giới hạn: viền đỏ nền trắng; đang vượt: nền đỏ chữ trắng; chưa xác nhận: viền xám, mảnh.
    function speed(dc as Graphics.Dc, state as NavState, over as Boolean, x as Number, y as Number, r as Number) as Void {
        if (state.limit <= 0) {
            return;
        }
        var ring = state.limitConfirmed ? Graphics.COLOR_RED : 0x8A8A8A;
        dc.setColor(over ? Graphics.COLOR_RED : ring, Graphics.COLOR_TRANSPARENT);
        dc.fillCircle(x, y, r);
        dc.setColor(over ? Graphics.COLOR_RED : Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.fillCircle(x, y, r - ((state.limitConfirmed || over) ? r / 5 + 1 : 3));
        dc.setColor(over ? Graphics.COLOR_WHITE : Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
        var font = (state.limit >= 100) ? Graphics.FONT_XTINY : Graphics.FONT_TINY;
        dc.drawText(x, y, font, state.limit.toString(),
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    // Biểu tượng camera và khoảng cách bên dưới. Chắc chắn: vàng đặc, ống kính đen.
    // Chưa chắc: chỉ có viền xám và dấu hỏi thay ống kính, để liếc qua không nhầm.
    function camera(dc as Graphics.Dc, state as NavState, x as Number, y as Number, s as Float) as Void {
        var sure = state.cameraM >= 0;
        var meters = sure ? state.cameraM : state.maybeCameraM;
        if (meters < 0) {
            return;
        }
        var bw = (40 * s).toNumber();
        var bh = (26 * s).toNumber();
        var top = y - bh / 2 - (6 * s).toNumber();
        var color = sure ? Graphics.COLOR_YELLOW : Graphics.COLOR_LT_GRAY;
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        dc.fillRectangle(x - (8 * s).toNumber(), top - (5 * s).toNumber(), (16 * s).toNumber(), (6 * s).toNumber());
        if (sure) {
            dc.fillRoundedRectangle(x - bw / 2, top, bw, bh, (5 * s).toNumber());
            dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
            dc.fillCircle(x, y - (6 * s).toNumber(), (8 * s).toNumber());
        } else {
            dc.setPenWidth(2);
            dc.drawRoundedRectangle(x - bw / 2, top, bw, bh, (5 * s).toNumber());
            dc.setPenWidth(1);
            dc.drawText(x, y - (6 * s).toNumber(), Graphics.FONT_XTINY, "?",
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        }
        // Cỡ nhỏ nhất thì không liếc được khi đang lái, nên bỏ chữ "m" để lấy chỗ cho số.
        var d = Format.distance(meters);
        dc.setColor(color, Graphics.COLOR_TRANSPARENT);
        dc.drawText(x, y + (26 * s).toNumber(), d[1].equals("m") ? Graphics.FONT_TINY : Graphics.FONT_XTINY, d[1].equals("m") ? d[0] : d[0] + d[1],
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }
}
