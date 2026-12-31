import Toybox.Lang;

// Trạng thái màn dẫn đường. Cập nhật từ thông điệp dạng từ điển khoá ngắn (giao thức `g` và `s`,
// xem protocol/messages.md), nên dữ liệu mẫu và thông điệp thật từ điện thoại đi cùng một đường.
class NavState {
    var maneuver as String = "?";     // m
    var stepM as Number = -1;         // d: mét tới bước kế tiếp; -1 = đang tới
    var road as String = "";          // n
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
        if (m != null) {
            var newManeuver = m as String;
            var newRoad = (msg.get("n") != null) ? (msg.get("n") as String) : "";
            var d = (msg.get("d") != null) ? (msg.get("d") as Number) : -1;
            if (!newManeuver.equals(maneuver) || !newRoad.equals(road) || d > stepTotalM) {
                stepTotalM = d;
            }
            maneuver = newManeuver;
            road = newRoad;
            stepM = d;
        }
        if (msg.get("e") != null) {
            etaMin = msg.get("e") as Number;
        }
        if (msg.get("rm") != null) {
            remainM = msg.get("rm") as Number;
        }
        applySpeed(msg);
    }

    function applySpeed(msg as Dictionary) as Void {
        if (msg.get("lim") != null) {
            limit = msg.get("lim") as Number;
        }
        if (msg.get("c") != null) {
            limitConfirmed = (msg.get("c") as Number) >= 2;
        }
        if (msg.get("o") != null) {
            over = msg.get("o") as Boolean;
        }
        if (msg.get("cam") != null) {
            cameraM = msg.get("cam") as Number;
        }
        if (msg.get("cu") != null) {
            maybeCameraM = msg.get("cu") as Number;
        }
        if (msg.get("kmh") != null) {
            speedKmh = msg.get("kmh") as Number;
        }
        if (msg.get("rn") != null) {
            hereRoad = msg.get("rn") as String;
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

    // 0..1: đã đi được bao nhiêu phần của bước hiện tại.
    function progress() as Float {
        if (noStep()) {
            return 0.0;
        }
        if (stepTotalM <= 0 || stepM < 0) {
            return (stepM < 0) ? 1.0 : 0.0;
        }
        var p = 1.0 - stepM.toFloat() / stepTotalM;
        if (p < 0) {
            return 0.0;
        }
        return (p > 1) ? 1.0 : p;
    }
}
