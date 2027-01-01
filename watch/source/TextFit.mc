import Toybox.Graphics;
import Toybox.Lang;

// Ngắt và cắt chữ cho vừa màn tròn.
module TextFit {
    // Ngắt theo từ, dòng thứ i không rộng quá widths[i]. Không vừa thì trả về null, hoặc thay phần thừa bằng "…" nếu cut.
    function wrap(dc as Graphics.Dc, text as String, font as Graphics.FontType,
            widths as Array<Number>, cut as Boolean) as Array<String>? {
        var words = [] as Array<String>;
        var rest = text;
        var idx = rest.find(" ");
        while (idx != null) {
            words.add(rest.substring(0, idx) as String);
            rest = rest.substring(idx + 1, rest.length()) as String;
            idx = rest.find(" ");
        }
        words.add(rest);

        var last = widths.size() - 1;
        var lines = [] as Array<String>;
        var current = "";
        for (var i = 0; i < words.size(); i++) {
            var candidate = current.length() == 0 ? words[i] : current + " " + words[i];
            if (current.length() == 0 || dc.getTextWidthInPixels(candidate, font) <= widths[lines.size()]) {
                current = candidate;
            } else if (lines.size() == last) {
                if (!cut) {
                    return null;
                }
                current = candidate;
                break;
            } else {
                lines.add(current);
                current = words[i];
            }
        }
        lines.add(current);
        for (var j = 0; j < lines.size(); j++) {
            lines[j] = trimSlash(lines[j]);
            if (dc.getTextWidthInPixels(lines[j], font) > widths[j]) {
                if (!cut) {
                    return null;
                }
                lines[j] = clip(dc, lines[j], font, widths[j]);
            }
        }
        return lines;
    }

    function clip(dc as Graphics.Dc, text as String, font as Graphics.FontType, maxW as Number) as String {
        var s = text;
        while (s.length() > 1 && dc.getTextWidthInPixels(s + "…", font) > maxW) {
            s = s.substring(0, s.length() - 1) as String;
        }
        return trimSlash(s) + "…";
    }

    // Tách "Phố A, rồi rẽ trái" (điện thoại thêm khi hai chỗ rẽ sát nhau) thành ["Phố A", "rồi rẽ trái"]; không có đuôi thì phần sau rỗng.
    function splitNext(text as String) as Array<String> {
        var at = text.find(", rồi ");
        if (at == null) {
            return [text, ""] as Array<String>;
        }
        return [text.substring(0, at) as String, text.substring(at + 2, text.length()) as String] as Array<String>;
    }

    // Cách viết gọn dần của một tên đường, để còn đọc được chữ cuối là chữ phân biệt ("Đường Nguyễn Văn Linh" và
    // "Đường Nguyễn Văn Cừ"): bỏ phần sau " / ", rồi bỏ "Đường", "Phố" ở đầu.
    function shorter(text as String) as Array<String> {
        var list = [text] as Array<String>;
        var s = text;
        var slash = s.find(" / ");
        if (slash != null && slash > 0) {
            s = s.substring(0, slash) as String;
            list.add(s);
        }
        var bare = dropKind(s);
        if (!bare.equals(s)) {
            list.add(bare);
        }
        return list;
    }

    // Giữ "Đường 70", "Đường tỉnh 72": bỏ chữ đầu thì phần còn lại không ra tên.
    function dropKind(s as String) as String {
        var colon = s.find(": "); // "Lối ra 3: Đường X"
        if (colon != null) {
            return (s.substring(0, colon + 2) as String) + dropKind(s.substring(colon + 2, s.length()) as String);
        }
        var kinds = ["Đường ", "Phố "] as Array<String>;
        for (var i = 0; i < kinds.size(); i++) {
            var n = kinds[i].length();
            if (s.length() > n && (s.substring(0, n) as String).equals(kinds[i])) {
                var c = s.substring(n, n + 1) as String;
                if (!c.equals(c.toLower())) {
                    return s.substring(n, s.length()) as String;
                }
            }
        }
        return s;
    }

    // Vẽ chữ quanh x, dòng đầu ở y, mỗi dòng i rộng tối đa widths[i]. Chọn cỡ lớn nhất trong fonts (xếp từ lớn tới nhỏ)
    // mà một cách viết nào đó còn vừa; không có thì cắt ở cỡ nhỏ nhất.
    function draw(dc as Graphics.Dc, text as String, x as Number, y as Number, lineH as Number,
            fonts as Array<Graphics.FontDefinition>, widths as Array<Number>) as Void {
        var ways = shorter(text);
        var font = fonts[fonts.size() - 1];
        var lines = null;
        for (var f = 0; f < fonts.size() && lines == null; f++) {
            for (var i = 0; i < ways.size() && lines == null; i++) {
                var l = wrap(dc, ways[i], fonts[f], widths, false);
                if (l != null) {
                    font = fonts[f];
                    lines = l;
                }
            }
        }
        if (lines == null) {
            lines = wrap(dc, ways[ways.size() - 1], font, widths, true) as Array<String>;
        }
        for (var n = 0; n < lines.size(); n++) {
            dc.drawText(x, y + n * lineH, font, lines[n],
                Graphics.TEXT_JUSTIFY_CENTER | Graphics.TEXT_JUSTIFY_VCENTER);
        }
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
