package io.github.pichu124.gnavigator.safety

import java.util.Locale

/** Câu đọc khi sắp tới camera. [overLimit]: đang chạy quá thì là số km/h giới hạn, không thì 0. */
class CameraCall(val camera: Camera, val m: Int, val overLimit: Int) {
    val text: String get() {
        val far = if (m > 100) (m + 25) / 50 * 50 else ((m + 5) / 10 * 10).coerceAtLeast(10)
        val what = when {
            camera.isSpot -> "là chỗ hay phạt tốc độ"
            camera.sure && camera.isSpeed -> "có camera đo tốc độ"
            camera.sure -> "có camera phạt nguội"
            camera.isSpeed -> "có thể có camera đo tốc độ"
            else -> "có thể có camera phạt nguội"
        }
        return "Phía trước $far mét $what." + if (overLimit > 0) " Bạn đang chạy quá tốc độ, giới hạn $overLimit." else ""
    }

    companion object { val LANGUAGE = Locale("vi", "VN") }
}
