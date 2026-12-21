import Toybox.Graphics;
import Toybox.Lang;
import Toybox.WatchUi;

// Màn mẫu cho bài thử 4: chữ Việt có dấu ở cỡ lớn, tên đường dài tự xuống tối đa hai dòng
// trong phần nhìn thấy của màn tròn.
class GnavView extends WatchUi.View {
    function initialize() {
        View.initialize();
    }

    function onUpdate(dc as Graphics.Dc) as Void {
        var w = dc.getWidth();
        var h = dc.getHeight();
        var cx = w / 2;
        var cy = h / 2;
        dc.setColor(Graphics.COLOR_BLACK, Graphics.COLOR_BLACK);
        dc.clear();

        dc.setColor(Graphics.COLOR_WHITE, Graphics.COLOR_TRANSPARENT);
        dc.drawText(cx, cy - 70, Graphics.FONT_NUMBER_MEDIUM, "250 m",
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);

        // Tên đường: khung rộng 76% màn hình, cao đủ hai dòng, đặt dưới tâm.
        var font = Graphics.FONT_MEDIUM;
        var lineH = dc.getFontHeight(font);
        var boxW = (w * 0.76).toNumber();
        var fitted = Graphics.fitTextToArea("Nguyễn Thị Minh Khai", font, boxW, lineH * 2, true);
        if (fitted != null) {
            dc.drawText(cx, cy + 10 + lineH, font, fitted,
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        }

        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawText(cx, h - 60, Graphics.FONT_XTINY, "gnavigator",
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }
}
