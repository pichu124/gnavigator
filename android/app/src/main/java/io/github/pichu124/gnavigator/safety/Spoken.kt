package io.github.pichu124.gnavigator.safety

import java.util.Locale

/** Câu đọc khi sắp tới camera. [over]: đang chạy quá tốc độ; [overLimit]: giới hạn km/h, 0 khi không chắc là số nào. */
class CameraCall(val camera: Camera, val m: Int, val over: Boolean, val overLimit: Int) {
    val text: String get() {
        val far = if (m > 100) (m + 25) / 50 * 50 else ((m + 5) / 10 * 10).coerceAtLeast(10)
        val what = when {
            camera.isSpot -> "là chỗ hay phạt tốc độ"
            camera.sure && camera.isSpeed -> "có camera đo tốc độ"
            camera.sure -> "có camera phạt nguội"
            camera.isSpeed -> "có thể có camera đo tốc độ"
            else -> "có thể có camera phạt nguội"
        }
        return "Phía trước $far mét $what." + when {
            !over -> ""
            overLimit > 0 -> " Bạn đang chạy quá tốc độ, giới hạn $overLimit."
            else -> " Bạn đang chạy quá tốc độ."
        }
    }

    companion object { val LANGUAGE = Locale("vi", "VN") }
}
