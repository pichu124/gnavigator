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

        var font = Graphics.FONT_MEDIUM;
        var lineH = dc.getFontHeight(font);
        var maxW = (w * 0.76).toNumber();
        var lines = wrapWords(dc, "Nguyễn Thị Minh Khai", font, maxW, 2);
        var y = cy + 30;
        for (var i = 0; i < lines.size(); i++) {
            dc.drawText(cx, y + i * lineH, font, lines[i],
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        }

        dc.setColor(Graphics.COLOR_LT_GRAY, Graphics.COLOR_TRANSPARENT);
        dc.drawText(cx, h - 60, Graphics.FONT_XTINY, "gnavigator",
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    // Ngắt theo từ, tối đa maxLines dòng, mỗi dòng không rộng quá maxW.
    // Phần không vừa ở dòng cuối được thay bằng dấu "…".
    function wrapWords(dc as Graphics.Dc, text as String, font as Graphics.FontType,
            maxW as Number, maxLines as Number) as Array<String> {
        var words = [] as Array<String>;
        var rest = text;
        var idx = rest.find(" ");
        while (idx != null) {
            words.add(rest.substring(0, idx) as String);
            rest = rest.substring(idx + 1, rest.length()) as String;
            idx = rest.find(" ");
        }
        words.add(rest);

        var lines = [] as Array<String>;
        var current = "";
        for (var i = 0; i < words.size(); i++) {
            var candidate = current.length() == 0 ? words[i] : current + " " + words[i];
            if (dc.getTextWidthInPixels(candidate, font) <= maxW || current.length() == 0) {
                current = candidate;
            } else {
                if (lines.size() == maxLines - 1) {
                    current = current + " " + words[i];
                    break;
                }
                lines.add(current);
                current = words[i];
            }
        }
        if (lines.size() == maxLines - 1 && dc.getTextWidthInPixels(current, font) > maxW) {
            while (current.length() > 1 && dc.getTextWidthInPixels(current + "…", font) > maxW) {
                current = current.substring(0, current.length() - 1) as String;
            }
            current = current + "…";
        }
        lines.add(current);
        return lines;
    }
}
