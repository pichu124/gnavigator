package io.github.pichu124.gnavigator.ui

/** Định dạng số kiểu Việt Nam, cùng cách làm tròn với watch/source/Format.mc. */
object Format {
    /** (số, đơn vị): dưới 1 km làm tròn 10 m; từ 1 km một chữ số thập phân; từ 10 km số nguyên. */
    fun distance(m: Int): Pair<String, String> = when {
        m < 0 -> "" to ""
        m < 995 -> "${(m + 5) / 10 * 10}" to "m"
        m < 9_950 -> ((m + 50) / 100).let { "${it / 10},${it % 10}" } to "km"
        else -> "${(m + 500) / 1000}" to "km"
    }

    fun distanceText(m: Int) = distance(m).let { (n, unit) -> "$n $unit" }

    fun clock(minuteOfDay: Int) = if (minuteOfDay < 0) "--:--" else "%02d:%02d".format(minuteOfDay % 1440 / 60, minuteOfDay % 60)

    /** Còn mấy phút tới giờ [etaMin]; giờ vừa trôi qua vài phút thì là 0, không phải gần một ngày. */
    fun minutesTo(etaMin: Int, nowMin: Int) = Math.floorMod(etaMin - nowMin, 1440).let { if (it > 1440 - 120) 0 else it }

    fun duration(seconds: Double): String {
        val min = Math.round(seconds / 60).toInt().coerceAtLeast(1)
        return if (min < 60) "$min phút" else "${min / 60} giờ ${min % 60} phút"
    }

    /** Cho chỗ hẹp: "34 phút", "1 giờ 05". */
    fun shortDuration(seconds: Double): String {
        val min = Math.round(seconds / 60).toInt().coerceAtLeast(1)
        return if (min < 60) "$min phút" else "${min / 60} giờ" + (if (min % 60 == 0) "" else " %02d".format(min % 60))
    }
}
