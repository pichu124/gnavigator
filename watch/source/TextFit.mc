import Toybox.Graphics;
import Toybox.Lang;

// Ngắt và cắt chữ cho vừa màn tròn.
module TextFit {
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
            current = trimSlash(current);
            while (current.length() > 1 && dc.getTextWidthInPixels(current + "…", font) > maxW) {
                current = current.substring(0, current.length() - 1) as String;
            }
            current = trimSlash(current) + "…";
        }
        lines.add(current);
        for (var j = 0; j < lines.size(); j++) {
            lines[j] = trimSlash(lines[j]);
        }
        return lines;
    }

    // Tách "Phố A, rồi rẽ trái" (điện thoại thêm khi hai chỗ rẽ sát nhau) thành ["Phố A", "rồi rẽ trái"]; không có đuôi thì phần sau rỗng.
    function splitNext(text as String) as Array<String> {
        var at = text.find(", rồi ");
        if (at == null) {
            return [text, ""] as Array<String>;
        }
        return [text.substring(0, at) as String, text.substring(at + 2, text.length()) as String] as Array<String>;
    }

    // Vẽ một dòng ở giữa (x, y) bằng cỡ chữ lớn nhất trong fonts (xếp từ lớn tới nhỏ) còn vừa maxW; vẫn không vừa thì cắt.
    function drawLine(dc as Graphics.Dc, text as String, x as Number, y as Number,
            fonts as Array<Graphics.FontDefinition>, maxW as Number) as Void {
        var font = fonts[fonts.size() - 1];
        for (var i = 0; i < fonts.size(); i++) {
            if (dc.getTextWidthInPixels(text, fonts[i]) <= maxW) {
                font = fonts[i];
                break;
            }
        }
        dc.drawText(x, y, font, wrapWords(dc, text, font, maxW, 1)[0],
            Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
    }

    // Bỏ dấu "/" treo ở đầu hoặc cuối dòng (tên đường kiểu "Vành đai 2 / Đường Láng" ngắt đúng chỗ "/").
    function trimSlash(line as String) as String {
        var s = line;
        while (s.length() >= 2 && (s.substring(s.length() - 2, s.length()) as String).equals(" /")) {
            s = s.substring(0, s.length() - 2) as String;
        }
        while (s.length() >= 2 && (s.substring(0, 2) as String).equals("/ ")) {
            s = s.substring(2, s.length()) as String;
        }
        return s;
    }
}
