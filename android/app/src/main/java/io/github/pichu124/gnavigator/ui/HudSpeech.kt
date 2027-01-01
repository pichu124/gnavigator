package io.github.pichu124.gnavigator.ui

import io.github.pichu124.gnavigator.link.Hud

/** Lời đọc cho TalkBack thay cho hình vẽ trên màn dẫn đường. */
object HudSpeech {
    private val TURNS = mapOf("S" to "Đi thẳng", "L" to "Rẽ trái", "R" to "Rẽ phải", "U" to "Quay đầu", "O" to "Vào vòng xuyến",
        "M" to "Nhập làn", "C" to "Đi tiếp", "D" to "Tới nơi")

    /** Viết trên đồng hồ thì ngắn cho vừa, đọc thì đủ câu. */
    private val RING = Regex(", rồi vòng xuyến$")

    /** null: không có gì để đọc. */
    fun of(h: Hud, offRoute: Boolean, gpsLost: Boolean): String? {
        val out = ArrayList<String>()
        if (h.guiding) out.add(if (offRoute) "Đi lệch tuyến, đang tìm lại đường" else listOf(
            TURNS[h.maneuver] ?: "Chỉ dẫn", if (h.stepM >= 0) "sau ${Format.distanceText(h.stepM)}" else "", h.road.replace(RING, ", rồi vào vòng xuyến"),
        ).filter { it.isNotEmpty() }.joinToString(", "))
        if (gpsLost) out.add("Mất GPS") else if (h.driving) {
            if (h.speedKmh >= 0) out.add("Tốc độ ${h.speedKmh}" + if (h.over) ", quá tốc độ" else "")
            if (h.limit > 0) out.add("Giới hạn ${h.limit}")
            if (h.cameraM >= 0) out.add("Camera sau ${Format.distanceText(h.cameraM)}")
            else if (h.maybeCameraM >= 0) out.add((if (h.isSpot) "Chỗ hay phạt tốc độ sau " else "Có thể có camera sau ") + Format.distanceText(h.maybeCameraM))
        }
        return out.joinToString(". ").ifEmpty { null }
    }
}
