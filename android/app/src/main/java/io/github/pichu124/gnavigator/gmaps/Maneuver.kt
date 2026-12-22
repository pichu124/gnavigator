package io.github.pichu124.gnavigator.gmaps

/** Kiểu bước dẫn đường, nhận theo ảnh mũi tên (largeIcon) của thông báo Google Maps. */
enum class Maneuver { STRAIGHT, LEFT, RIGHT, U_TURN, ROUNDABOUT, MERGE, CONTINUE, DESTINATION, UNKNOWN;

    companion object {
        /**
         * Mã ảnh: 16 ký tự hex đầu của SHA-256 ảnh PNG (cách app ghi `gnav-notiflog` lưu ảnh).
         * Lấy từ 2 chuyến ghi thật (21–22/12/2026, Maps 26.50, OnePlus Ace 3, ảnh 144×144). Cùng kiểu mũi tên
         * cho cùng mã ở cả hai chuyến. Bảng này tạm thời: đổi phiên bản Maps hoặc mật độ màn hình có thể đổi ảnh,
         * nên app thật cần phân loại theo hình dạng; khi đó bảng này dùng để kiểm thử.
         */
        val KNOWN_ICONS: Map<String, Maneuver> = mapOf(
            "cca684a23cd57755" to STRAIGHT,      // mũi tên thẳng, đuôi gạch: bắt đầu đi theo đường
            "b4c26271a8972dbf" to RIGHT,
            "d8706296ba78780d" to LEFT,
            "aac42869a3d170a7" to U_TURN,        // quay đầu bên trái
            "a2aca830c40aeced" to ROUNDABOUT,    // vòng xuyến, ra bên phải
            "c7b60e9a41537a9a" to MERGE,         // nhập vào đường chính từ bên trái
            "8087a198a2fc92cb" to CONTINUE,      // hai nhánh nhập làm một: đi tiếp
            "e0f116589a821442" to DESTINATION,   // ghim điểm đến bên đường
        )

        fun fromIconHash(hash: String?): Maneuver = hash?.let { KNOWN_ICONS[it] } ?: UNKNOWN
    }
}
