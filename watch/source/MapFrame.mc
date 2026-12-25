import Toybox.Graphics;
import Toybox.Lang;

// Phần chung của hai trang bản đồ, vẽ đè lên bản đồ. Dải trên: mũi tên và khoảng cách tới bước kế tiếp,
// hoặc tốc độ khi không có chỉ dẫn. Dải dưới: tên đường. Mép trái: biển tốc độ. Mép phải: camera.
module MapFrame {
    const TOP = 0.22;     // phần màn hình dành cho dải trên và chỗ bắt đầu dải dưới
    const BOTTOM = 0.82;

    // note: lời nhắc thay cho tên đường, chữ vàng; rỗng nếu không có gì cần nhắc.
    function draw(dc as Graphics.Dc, session as Session, note as String) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        var cx = w / 2;
        var center = Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER;
        var state = session.state;

        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
        dc.fillRectangle(0, 0, w, (h * TOP).toNumber());
        dc.fillRectangle(0, (h * BOTTOM).toNumber(), w, h - (h * BOTTOM).toNumber());

        var topY = (h * 0.14).toNumber();
        if (session.silentSeconds() > 0) {
            dc.setColor(Graphics.COLOR_RED, Graphics.COLOR_TRANSPARENT);
            dc.drawText(cx, topY, Graphics.FONT_TINY, "Mất tín hiệu", center);
        } else if (!session.guiding) {
            dc.setColor(state.over ? Graphics.COLOR_RED : Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
            if (session.driving && state.speedKmh >= 0) {
                dc.drawText(cx, topY, Graphics.FONT_MEDIUM, state.speedKmh + " km/h", center);
            } else {
                dc.drawText(cx, topY, Graphics.FONT_TINY, "Hết dẫn đường", center);
            }
        } else {
            var text = "Đang tới";
            var size = Graphics.FONT_TINY; // chữ dài, cỡ lớn thì bị mép tròn cắt
            if (state.stepM >= 0) {
                size = Graphics.FONT_MEDIUM;
                var d = Format.distance(state.stepM);
                text = d[0] + " " + d[1];
            }
            Arrows.draw(dc, state.maneuver, (w * 0.34).toNumber(), topY, 0.6 * w / 454.0);
            dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
            dc.drawText((w * 0.43).toNumber(), topY, size, text,
                Graphics.TEXT_JUSTIFY_LEFT | Graphics.TEXT_JUSTIFY_VCENTER);
        }

        var warn = note.length() > 0;
        var bottom = warn ? note : (session.guiding ? state.road : state.hereRoad);
        var room = (w * 0.62).toNumber(); // mặt tròn, chữ dài hơn thì bị mép cắt
        var font = (dc.getTextWidthInPixels(bottom, Graphics.FONT_TINY) <= room) ? Graphics.FONT_TINY : Graphics.FONT_XTINY;
        var lines = TextFit.wrapWords(dc, bottom, font, room, 1);
        dc.setColor(warn ? Graphics.COLOR_YELLOW : Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(cx, (h * 0.87).toNumber(), font, lines[0], center);
        Signs.speed(dc, state, (w * 0.12).toNumber(), (h * 0.50).toNumber(), (34 * w / 454.0).toNumber());
        if (state.cameraM >= 0 || state.maybeCameraM >= 0) {
            // Nền đen để chữ đọc được trên bản đồ.
            dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_TRANSPARENT);
            dc.fillRoundedRectangle((w * 0.76).toNumber(), (h * 0.41).toNumber(), (w * 0.22).toNumber(), (h * 0.16).toNumber(), 10);
            Signs.camera(dc, state, (w * 0.87).toNumber(), (h * 0.48).toNumber(), w / 454.0);
        }
        if (!session.live) {
            dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
            dc.drawText(cx, (h * 0.95).toNumber(), Graphics.FONT_XTINY, "mẫu", center);
        }
    }
}
