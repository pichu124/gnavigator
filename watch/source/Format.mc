import Toybox.Lang;

// Định dạng số kiểu Việt Nam: dấu phẩy thập phân, giờ 24h.
module Format {
    // Trả về [số, đơn vị]: dưới 1 km làm tròn 10 m; từ 1 km một chữ số thập phân; từ 10 km số nguyên.
    function distance(m as Number) as Array<String> {
        if (m < 0) {
            return ["", ""];
        }
        if (m < 1000) {
            var r = ((m + 5) / 10) * 10;
            return [r.toString(), "m"];
        }
        if (m < 10000) {
            var tenths = (m + 50) / 100;
            return [(tenths / 10).toString() + "," + (tenths % 10).toString(), "km"];
        }
        return [((m + 500) / 1000).toString(), "km"];
    }

    function clock(minuteOfDay as Number) as String {
        if (minuteOfDay < 0) {
            return "--:--";
        }
        var m = minuteOfDay % 1440;
        return (m / 60).format("%02d") + ":" + (m % 60).format("%02d");
    }
}
