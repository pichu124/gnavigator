package io.github.pichu124.gnavigator.ui

/**
 * Dòng tên đường trong chỉ dẫn. Hai chỗ rẽ sát nhau thì tên kèm ", rồi rẽ trái" (RouteGuide): phần đó không được mất,
 * nên khi không vừa một dòng thì tên đường bị cắt, còn phần "rồi…" xuống dòng riêng.
 */
object RoadLine {
    private const val THEN = ", rồi "

    /** Các dòng cần viết. [measure]: bề rộng của chữ; [cut]: cắt chữ cho vừa bề rộng, thêm "…". */
    fun lines(road: String, room: Float, measure: (String) -> Float, cut: (String, Float) -> String): List<String> {
        val at = road.lastIndexOf(THEN)
        val name = if (at < 0) road else road.substring(0, at)
        val then = if (at < 0) "" else road.substring(at + 2)
        return when {
            then.isEmpty() -> listOf(if (measure(road) <= room) road else cut(road, room))
            name.isBlank() -> listOf(then.replaceFirstChar(Char::uppercase))
            measure(road) <= room -> listOf(road)
            else -> listOf(if (measure(name) <= room) name else cut(name, room), then)
        }
    }

    fun hasThen(road: String) = THEN in road
}
