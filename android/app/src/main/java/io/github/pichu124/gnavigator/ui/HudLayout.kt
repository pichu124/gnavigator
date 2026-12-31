package io.github.pichu124.gnavigator.ui

/** Ô chữ nhật, pixel. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    fun hits(o: Box) = left < o.right && o.left < right && top < o.bottom && o.top < bottom
}

/**
 * Chỗ của các thẻ (tốc độ, camera, biển báo) và các nút nổi trên bản đồ, để không cái nào đè cái nào. Màn cao thì nút
 * xếp chồng ở góc trái; màn thấp (xoay ngang) thì xếp thành một hàng cạnh thẻ tốc độ.
 */
class HudLayout(
    /** Khoảng trống giữa tấm biển chỉ đường (hoặc ô tìm) và bảng dưới, đã trừ tai thỏ và thanh điều hướng. */
    room: Box, dp: Float,
    limit: Boolean, speed: Boolean,
    /** Bề rộng thẻ camera theo chữ; null khi không có camera. */
    camera: Float?,
    /** Như trên, cho từng biển báo, gần trước. */
    signs: List<Float>,
    /** Số nút ở góc trái (cờ, loa) và có nút "về vị trí" không. */
    leftButtons: Int, recenter: Boolean,
) {
    val speedBox: Box?
    /** Biển giới hạn và số tốc độ nằm cạnh nhau, vì xếp dọc thì thừa ra ngoài. */
    val wide: Boolean
    val cameraBox: Box?
    /** Có thể ít hơn số biển xin hiện, khi không đủ chỗ. */
    val signBoxes: List<Box>
    /** Nút ở góc trái, cái đầu nằm dưới cùng. */
    val buttons: List<Box>
    val recenterBox: Box?

    init {
        val left = room.left + EDGE * dp
        val right = room.right - EDGE * dp
        // Tính như lúc nào cũng đủ thẻ, để nút không nhảy chỗ mỗi khi có camera.
        val tight = room.height < (SPEED_TALL + GAP + 2 * STEP) * dp
        val size = BUTTON * dp
        val low = room.bottom - EDGE * dp

        wide = limit && speed && room.height < (SPEED_TALL + GAP) * dp
        speedBox = when {
            !limit && !speed -> null
            wide -> Box(left, room.top, left + 152 * dp, room.top + 80 * dp)
            else -> Box(left, room.top, left + 80 * dp, room.top + ((if (limit) 76 else 4) + (if (speed) 58 else 4)) * dp)
        }

        var x = if (speedBox == null) left else speedBox.right + EDGE * dp
        fun next() = Box(x, low - size, x + size, low).also { x += STEP * dp }
        if (tight) {
            buttons = List(leftButtons) { next() }
            recenterBox = if (recenter) next() else null
        } else {
            buttons = List(leftButtons) { i -> (low - i * STEP * dp).let { Box(left, it - size, left + size, it) } }
            recenterBox = if (recenter) Box(right - size, low - size, right, low) else null
        }

        // Thẻ sát mép phải, rộng theo tên nhưng không lấn sang thẻ tốc độ hay hàng nút.
        val from = if (tight) x - EDGE * dp + GAP * dp else left + (80 + GAP) * dp
        val floor = if (recenterBox != null && !tight) recenterBox.top - GAP * dp else room.bottom - GAP * dp
        fun card(want: Float, least: Int, top: Float, tall: Int) = Box(right - want.coerceIn(least * dp, maxOf(least * dp, right - from)), top, right, top + tall * dp)
        cameraBox = camera?.let { card(it, 156, room.top, 78) }
        val top = if (cameraBox == null) room.top else cameraBox.bottom + GAP * dp
        signBoxes = signs.mapIndexed { i, w -> card(w, 130, top + i * 64 * dp, 56) }.filter { it.bottom <= floor }
    }

    private companion object {
        const val EDGE = 12
        const val GAP = 8
        const val BUTTON = 56
        const val STEP = BUTTON + EDGE
        const val SPEED_TALL = 134
    }
}
