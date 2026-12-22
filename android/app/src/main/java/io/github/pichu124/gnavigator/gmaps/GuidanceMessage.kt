package io.github.pichu124.gnavigator.gmaps

import io.github.pichu124.gnavigator.Protocol

/**
 * Đổi một bản cập nhật dẫn đường thành thông điệp `g` gửi sang đồng hồ (xem protocol/messages.md).
 * Khoá ngắn để thông điệp nhỏ; đồng hồ đọc bằng NavState.apply.
 */
object GuidanceMessage {
    fun code(m: Maneuver): String = when (m) {
        Maneuver.STRAIGHT -> "S"
        Maneuver.LEFT -> "L"
        Maneuver.RIGHT -> "R"
        Maneuver.U_TURN -> "U"
        Maneuver.ROUNDABOUT -> "O"
        Maneuver.MERGE -> "M"
        Maneuver.CONTINUE -> "C"
        Maneuver.DESTINATION -> "D"
        Maneuver.UNKNOWN -> "?"
    }

    /** Tên hiện trên đồng hồ: tên đường; nếu không có thì đường đang hướng tới; cuối cùng là nguyên dòng. */
    fun displayRoad(u: NavUpdate): String =
        u.road.ifEmpty { u.toward ?: u.stepText }

    fun build(u: NavUpdate, m: Maneuver): Map<String, Any> = buildMap {
        put("v", Protocol.VERSION)
        put("k", "g")
        put("m", code(m))
        put("d", u.stepDistanceM ?: -1)
        put("n", displayRoad(u))
        u.etaMinuteOfDay?.let { put("e", it) }
        u.remainingM?.let { put("rm", it) }
        u.remainingS?.let { put("rs", it) }
    }
}
