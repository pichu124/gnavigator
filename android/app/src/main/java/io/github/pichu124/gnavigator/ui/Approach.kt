package io.github.pichu124.gnavigator.ui

/** Phần quãng đường còn lại tới camera, tính từ lúc app bắt đầu báo nó. */
class Approach {
    private var from = 0
    private var last = -1

    /** [m] mét còn lại, -1 khi không báo gì; trả về 1 lúc mới báo, về 0 khi tới nơi. */
    fun left(m: Int): Float {
        // Số mét nhích lên chút là do GPS; tăng hẳn là đã sang camera khác.
        if (m < 0) from = 0 else if (last < 0 || m > last + JUMP_M) from = m
        last = m
        return if (m <= 0 || from <= 0) 0f else (m.toFloat() / from).coerceAtMost(1f)
    }

    private companion object { const val JUMP_M = 60 }
}
