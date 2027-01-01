import Toybox.Lang;

// Trạng thái màn dẫn đường. Cập nhật từ thông điệp dạng từ điển khoá ngắn (giao thức `g` và `s`,
// xem protocol/messages.md), nên dữ liệu mẫu và thông điệp thật từ điện thoại đi cùng một đường.
class NavState {
    var maneuver as String = "?";     // m
    var stepM as Number = -1;         // d: mét tới bước kế tiếp; -1 = đang tới
    var road as String = "";          // n
    var stepNo as Number = -1;        // st: số của chỗ rẽ này; -1: điện thoại không cho
    var exitTurn as Number = 90;      // ra: vòng xuyến ra hướng nào so với hướng vào, độ, dương là bên phải
    var etaMin as Number = -1;        // e: giờ đến, phút trong ngày
    var remainM as Number = -1;       // rm: quãng còn lại (m)
    var stepTotalM as Number = 0;     // khoảng cách lúc bắt đầu bước, để vẽ vành tiến độ

    var limit as Number = 0;          // lim: giới hạn tốc độ km/h; 0 = không rõ
    var limitConfirmed as Boolean = false; // c >= 2: Bình đã xác nhận hoặc OSM
    var over as Boolean = false;      // o: đang vượt
    var cameraM as Number = -1;       // cam: mét tới camera phía trước; -1 = không có
    var maybeCameraM as Number = -1;  // cu: như cam, cho camera chưa chắc chắn; điện thoại chỉ gửi khi cam = -1
    var speedKmh as Number = -1;      // kmh: tốc độ hiện tại theo GPS điện thoại; -1 = không có
    var hereRoad as String = "";      // rn: tên đường đang đi (khác n: đường sắp rẽ vào)

    function initialize() {
    }

    function apply(msg as Dictionary) as Void {
        var k = msg.get("k");
        if (k instanceof String && k.equals("s")) {
            applySpeed(msg);
            return;
        }
        var m = msg.get("m");
        if (m instanceof String) {
            var n = msg.get("n");
            var newRoad = (n instanceof String) ? n : "";
            var d = number(msg, "d", -1);
            if (!m.equals(maneuver) || !newRoad.equals(road) || d > stepTotalM) {
                stepTotalM = d;
            }
            maneuver = m;
            road = newRoad;
            stepM = d;
            exitTurn = number(msg, "ra", 90);
            stepNo = number(msg, "st", -1);
        }
        etaMin = number(msg, "e", etaMin);
        remainM = number(msg, "rm", remainM);
        applySpeed(msg);
    }

    // Trường thiếu hoặc sai kiểu thì giữ giá trị cũ: một tin hỏng không được làm sập app giữa đường.
    private function number(msg as Dictionary, key as String, old as Number) as Number {
        var v = msg.get(key);
        return (v instanceof Number) ? v : old;
    }

    function applySpeed(msg as Dictionary) as Void {
        limit = number(msg, "lim", limit);
        limitConfirmed = number(msg, "c", limitConfirmed ? 2 : 0) >= 2;
        var o = msg.get("o");
        if (o instanceof Boolean) {
            over = o;
        }
        cameraM = number(msg, "cam", cameraM);
        maybeCameraM = number(msg, "cu", maybeCameraM);
        speedKmh = number(msg, "kmh", speedKmh);
        var rn = msg.get("rn");
        if (rn instanceof String) {
            hereRoad = rn;
        }
    }

    // Giờ đến và quãng còn lại có thể thiếu trong thông điệp thật: thiếu thì là không biết, không phải số của lần trước.
    function forgetRemaining() as Void {
        etaMin = -1;
        remainM = -1;
    }

    // Hết dẫn đường: chuyến sau không được thấy lại gì của chuyến này.
    function clearGuidance() as Void {
        maneuver = "?";
        stepM = -1;
        stepTotalM = 0;
        road = "";
        forgetRemaining();
    }

    // Chưa có bước nào để chỉ: đang tìm lại đường, hoặc không đọc được. Khác với "đang tới" (stepM cũng là -1).
    function noStep() as Boolean {
        return stepM < 0 && maneuver.equals("?");
    }

    function clearSpeed() as Void {
        limit = 0;
        limitConfirmed = false;
        over = false;
        cameraM = -1;
        maybeCameraM = -1;
        speedKmh = -1;
        hereRoad = "";
    }

    // 0..1: đã đi được bao nhiêu phần của bước hiện tại, khi còn left mét.
    function progress(left as Number) as Float {
        if (noStep()) {
            return 0.0;
        }
        if (left < 0) {
            return 1.0;
        }
        if (stepTotalM <= 0) {
            return 0.0;
        }
        var p = 1.0 - left.toFloat() / stepTotalM;
        if (p < 0) {
            return 0.0;
        }
        return (p > 1) ? 1.0 : p;
    }
}
