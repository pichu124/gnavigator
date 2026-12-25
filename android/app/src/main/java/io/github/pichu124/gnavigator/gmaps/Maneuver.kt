package io.github.pichu124.gnavigator.gmaps

/** Kiểu bước dẫn đường, nhận theo ảnh mũi tên (largeIcon) của thông báo Google Maps. */
enum class Maneuver { STRAIGHT, LEFT, RIGHT, U_TURN, ROUNDABOUT, MERGE, CONTINUE, DESTINATION, UNKNOWN;

    companion object {
        /**
         * Mã ảnh: 16 ký tự hex đầu của SHA-256 ảnh PNG (cách app ghi `gnav-notiflog` lưu ảnh).
         * Lấy từ 2 chuyến ghi thật (21–22/12/2026, Maps 26.50, OnePlus Ace 3, ảnh 144×144). Cùng kiểu mũi tên
         * cho cùng mã ở cả hai chuyến. Ảnh ngoài bảng (kiểu khác, phiên bản Maps khác) thì nhận theo hình dạng,
         * xem [ArrowShape].
         */
        val KNOWN_ICONS: Map<String, Maneuver> = mapOf(
            "cca684a23cd57755" to STRAIGHT,      // mũi tên thẳng, đuôi gạch: bắt đầu đi theo đường
            "b4c26271a8972dbf" to RIGHT,
            "8269a2e8bd60c8c0" to RIGHT,         // hai nhánh, đi nhánh bên phải (gặp ngày 25/12/2026)
            "d8706296ba78780d" to LEFT,
            "aac42869a3d170a7" to U_TURN,        // quay đầu bên trái
            "a2aca830c40aeced" to ROUNDABOUT,    // vòng xuyến, ra bên phải
            "c7b60e9a41537a9a" to MERGE,         // nhập vào đường chính từ bên trái
            "8087a198a2fc92cb" to CONTINUE,      // hai nhánh nhập làm một: đi tiếp
            "e0f116589a821442" to DESTINATION,   // ghim điểm đến bên đường
        )

        fun fromIconHash(hash: String?): Maneuver = hash?.let { KNOWN_ICONS[it] } ?: UNKNOWN

        /**
         * Hình không có đầu mũi tên mà bước kế tiếp dài đúng bằng quãng còn lại thì đó là nơi đến. Đúng với cả 116 bản
         * cập nhật có hình điểm đến ở 2 chuyến ghi, và không gặp ở kiểu mũi tên nào khác.
         */
        fun isArrival(u: NavUpdate): Boolean {
            val left = u.remainingM ?: return false
            return if (u.stepDistanceM == null) left <= 100 else u.stepDistanceM == left
        }
    }
}
